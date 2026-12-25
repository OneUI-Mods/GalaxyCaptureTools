package net.ryuya_dev.galaxycapture.compat

import net.ryuya_dev.galaxycapture.BuildConfig
import android.content.*
import android.database.Cursor
import android.net.Uri
import android.os.*
import net.ryuya_dev.galaxycapture.BackgroundExecutors
import java.io.File
import org.json.JSONObject

/** モジュール管理下の固定ターゲットを解析しキャッシュするプロバイダ。外部から任意 APK やクエリは受け付けない。 */
class DexKitProvider : ContentProvider() {
    private val worker = BackgroundExecutors.serial("DexKitFirstStartup")
    private val discovery = DiscoveryQueue(worker, notifyReady = {
        val app = requireNotNull(context)
        app.contentResolver.notifyChange(Uri.parse("content://${app.packageName}.dexkit/ready"), null)
    })
    private val discoveryStarts = java.util.concurrent.atomic.AtomicInteger()

    override fun onCreate(): Boolean {
        // 起動時のメインスレッドブロックを避けるため、バックグラウンド単一スレッドで初期化する。
        BackgroundExecutors.executeSafely(worker, { android.util.Log.w("GalaxyCapture", "Discovery unavailable", it) }) { refresh() }
        return true
    }

    private fun catalog(): JSONObject =
        DexKitProvider::class
            .java
            .classLoader!!
            .getResourceAsStream("oneui-dexkit-profiles.json")!!
            .bufferedReader()
            .use { JSONObject(it.readText()) }

    private fun identity(pkg: String): Pair<String, List<File>>? =
        try {
            val c = context!!
            val version = c.packageManager.getPackageInfo(pkg, 0)
            val info = requireNotNull(version.applicationInfo)
            val paths = (listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()).map(::File)
            val moduleVersion = BuildConfig.VERSION_CODE.toLong()
            val key =
                buildIdentityKey(
                    schema = DexKitConfig.SCHEMA,
                    moduleVersion = moduleVersion,
                    profileHash = DexKitConfig.PROFILE_HASH,
                    sdkInt = Build.VERSION.SDK_INT,
                    fingerprint = Build.FINGERPRINT,
                    packageName = pkg,
                    hostVersionCode = version.longVersionCode,
                    lastUpdateTime = version.lastUpdateTime,
                    apkEntries = paths.map { "${it.path}:${it.length()}:${it.lastModified()}" },
                )
            key to paths
        } catch (_: Exception) {
            null
        }

    private data class Binding(val paths: List<File>, val result: GenerationStore.Result?)

    /** 一度取得したパッケージ情報を探索の予約と応答の両方で使用する。 */
    private fun refresh(): Map<String, Binding> {
        val app = requireNotNull(context)
        val targets = DexKitConfig.PROFILE_PACKAGES[Build.VERSION.SDK_INT].orEmpty()
        val identities = DexKitConfig.TARGETS.filter { it in targets }.mapNotNull { pkg ->
            identity(pkg)?.let { pkg to it }
        }
        return synchronized(discovery) {
            identities.associate { (pkg, identity) ->
                val (generation, files) = identity
                val result = discovery.request(pkg, generation) {
                    val store = GenerationStore(File(app.filesDir, "dexkit-bindings/$pkg"))
                    val resolved = store.readOrExplore(generation) { explore(pkg, files.first()) }
                    store.pruneExcept(setOf(GenerationStore.digest(generation)))
                    resolved
                }
                pkg to Binding(files, result)
            }
        }
    }

    private fun explore(pkg: String, apk: File): Map<String, String?> {
        discoveryStarts.incrementAndGet()
        val profiles = catalog().getJSONArray("profiles")
        val output = linkedMapOf<String, String?>()
        var matchedProfile = false
        for (i in 0 until profiles.length()) {
            val profile = profiles.getJSONObject(i)
            if (
                profile.getString("package") != pkg ||
                    profile.getInt("sdk") != Build.VERSION.SDK_INT
            )
                continue
            // プロファイルはベース APK を対象とする。未知の split は推測しない。
            val resolved = DexKitEngine.explore(apk, profile)
            for ((key, value) in resolved) {
                if (!output.containsKey(key)) output[key] = value
                else if (output[key] != value) output[key] = null
            }
            matchedProfile = true
        }
        check(matchedProfile) { "No reviewed Android profile" }
        return output
    }

    private fun clearAllCaches() {
        val app = requireNotNull(context)
        discovery.reset(clear = {
            for (dirName in listOf("dexkit-bindings", "dexkit-features")) {
                val root = File(app.filesDir, dirName)
                if (!root.exists()) continue
                val directories = checkNotNull(root.listFiles())
                for (sub in directories) if (sub.isDirectory) GenerationStore(sub).clear()
            }
        }, refresh = { refresh() })
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val uid = Binder.getCallingUid()
        val own = uid == context!!.applicationInfo.uid
        if (method == "reset") {
            require(own) { "Reset caller unavailable" }
            clearAllCaches()
            return Bundle.EMPTY
        }
        if (method == "status") {
            require(own || uid == 2000 || uid == 0) { "Status caller unavailable" }
            refresh()
            val (state, results) = discovery.status()
            return Bundle().apply {
                putString("state", state)
                putInt("completed", results.size)
                putInt("discoveryStarts", discoveryStarts.get())
                for ((pkg, value) in results) {
                    putString(pkg, value.state)
                    putInt("$pkg.unresolved", value.bindings.values.count { it == null })
                }
            }
        }
        require(
            method in setOf("bindings", "feature_begin", "feature_finish", "feature_release") &&
                arg != null &&
                (own || arg in DexKitConfig.HOSTS),
        ) {
            "Unsupported request"
        }
        require(own || context!!.packageManager.getPackagesForUid(uid).orEmpty().contains(arg)) {
            "Host UID mismatch"
        }
        if (method.startsWith("feature_")) return discovery.withFeatures { feature(method, checkNotNull(extras)) }
        val merged = linkedMapOf<String, String?>()
        var ready = true
        for ((pkg, binding) in refresh()) {
            val result = binding.result
            if (result == null) {
                ready = false
                continue
            }
            val data =
                if (result.state == "ready") result.bindings
                else DexKitConfig.CLASSES_BY_TARGET[pkg].orEmpty().associate { "C:$it" to null }
            DexRuntimeCache.putList(merged, "$pkg|paths", binding.paths.map { it.path })
            for ((key, value) in data) merged["$pkg|$key"] = value
        }
        return Bundle().apply {
            putInt("moduleVersion", BuildConfig.VERSION_CODE)
            putBoolean("ready", ready)
            if (ready) {
                val bytes = GenerationStore.encode(GenerationStore.Result("ready", merged))
                check(bytes.size <= 512 * 1024) { "Binding bundle too large" }
                putByteArray("snapshot", bytes)
            }
        }
    }

    /** 許可された機能プレフィックスかつインストール済みターゲット APK のみにキャッシュアクセスを許可する。 */
    private fun feature(method: String, request: Bundle): Bundle {
        val rule = checkNotNull(request.getString("rule"))
        require(rule.length <= 4096 && DexKitConfig.FEATURE_PREFIXES.any { rule.startsWith(it) }) {
            "Unrecognized feature rule"
        }
        val apk = checkNotNull(request.getString("apk"))
        val sources =
            DexKitConfig.TARGETS.mapNotNull { pkg ->
                identity(pkg)?.let { Triple(pkg, it.first, it.second) }
            }
        val source =
            sources.singleOrNull { (_, _, files) -> files.any { it.path == apk } }
                ?: throw SecurityException("Feature APK is not an installed target")
        val store = GenerationStore(File(context!!.filesDir, "dexkit-features/${source.first}"))
        val generation = source.second + "|feature=" + rule
        return Bundle().apply {
            when (method) {
                "feature_begin" -> {
                    val claim = store.beginExternal(generation)
                    claim.token?.let { putString("token", it) }
                    val bytes = GenerationStore.encode(claim.result)
                    check(bytes.size <= 512 * 1024)
                    putByteArray("snapshot", bytes)
                }
                "feature_release" -> {
                    putBoolean(
                        "released",
                        store.releaseExternal(generation, checkNotNull(request.getString("token"))),
                    )
                }
                else -> {
                    val bytes = checkNotNull(request.getByteArray("snapshot"))
                    require(bytes.size <= 512 * 1024)
                    val saved =
                        store.finishExternal(
                            generation,
                            checkNotNull(request.getString("token")),
                            GenerationStore.decode(bytes),
                        )
                    if (saved) {
                        store.pruneExcess(GenerationStore.digest(generation))
                    }
                    putBoolean("saved", saved)
                }
            }
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException()

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = throw UnsupportedOperationException()

    companion object {
        /** 世代識別子キーを `|` 区切りで組み立てる。 */
        internal fun buildIdentityKey(
            schema: Int,
            moduleVersion: Long,
            profileHash: String,
            sdkInt: Int,
            fingerprint: String,
            packageName: String,
            hostVersionCode: Long,
            lastUpdateTime: Long,
            apkEntries: List<String>,
        ): String {
            val parts =
                buildList {
                    add(schema.toString())
                    add(moduleVersion.toString())
                    add(profileHash)
                    add(sdkInt.toString())
                    add(fingerprint)
                    add(packageName)
                    add(hostVersionCode.toString())
                    add(lastUpdateTime.toString())
                    addAll(apkEntries)
                }
            return parts.joinToString("|")
        }
    }
}
