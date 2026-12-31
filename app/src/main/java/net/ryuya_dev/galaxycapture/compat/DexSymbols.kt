package net.ryuya_dev.galaxycapture.compat

import net.ryuya_dev.galaxycapture.BuildConfig
import net.ryuya_dev.galaxycapture.BackgroundExecutors
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.util.WeakHashMap

/** フック内の参照解決では APK 別の検証済みキャッシュだけを使用する。 */
object DexSymbols {
    private data class Group(
        val paths: List<String>,
        val bindings: Map<String, String?>,
        val ambiguous: Boolean = false,
    ) {
        val classes =
            bindings.entries
                .filter { it.key.startsWith("C:") && it.value != null }
                .associate { it.value!! to it.key.removePrefix("C:") }
        val invocations =
            bindings.entries
                .filter { it.key.startsWith("M:") }
                .groupBy { entry ->
                    val key = entry.key
                    val params = key.substringAfter('(').removeSuffix(")")
                    key.substringBefore('(') +
                        "#" +
                        if (params.isEmpty()) 0 else params.count { it == ',' } + 1
                }
                .mapValues { (_, entries) -> entries.map { it.value }.distinct() }
        val members =
            buildMap<String, String> {
                for ((key, value) in bindings) {
                    if (value == null || (!key.startsWith("M:") && !key.startsWith("F:"))) continue
                    val owner = key.substring(2).substringBefore('#')
                    val actualOwner = bindings["C:$owner"] ?: owner
                    val legacy = key.substringAfter('#').substringBefore('(')
                    val suffix = if (key.startsWith("M:")) "(" + key.substringAfter('(') else ""
                    val actualKey = key.take(2) + actualOwner + "#" + value + suffix
                    val old = get(actualKey)
                    put(actualKey, if (old != null && old != legacy) "!ambiguous" else legacy)
                }
            }
    }

    private data class Snapshot(val epoch: Long, val groups: List<Group>)

    @Volatile private var snapshot = Snapshot(0, emptyList())
    private val worker by lazy { BackgroundExecutors.serial("GalaxyCaptureSymbols", daemon = true) }
    private data class Waiter(val requireProof: Boolean, val action: () -> Unit)
    private val waiting = mutableListOf<Waiter>()
    private var configured = false
    @Volatile private var prepared = false
    private var reviewedHost = false
    private var epoch = 0L
    private var readyObserver: Pair<Context, ContentObserver>? = null

    fun detachObserver() {
        synchronized(waiting) {
            epoch++
            waiting.clear()
        }
        worker.execute { unregister() }
    }

    private fun unregister() {
        readyObserver?.let { (context, observer) ->
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
        }
        readyObserver = null
    }

    /** 既知の版はパッケージ確認後、未知の版と再接続は探索完了後にメインスレッドで開始する。 */
    fun whenPrepared(context: Context, requireProof: Boolean = false, action: () -> Unit) {
        if (context.packageName !in DexKitConfig.HOSTS) {
            action()
            return
        }
        synchronized(waiting) {
            if (!prepared && (requireProof || !reviewedHost)) {
                waiting += Waiter(requireProof, action)
                configure(context)
                return
            }
        }
        action()
    }

    private fun publish(ticket: Long, groups: List<Group>, reviewed: Boolean, complete: Boolean) {
        val actions = synchronized(waiting) {
            if (ticket != epoch) return
            snapshot = Snapshot(snapshot.epoch + 1, groups)
            reviewedHost = reviewed
            prepared = complete
            waiting.filter { complete || (reviewed && !it.requireProof) }.also { waiting.removeAll(it) }
        }
        val main = Handler(Looper.getMainLooper())
        for (request in actions) main.post {
            if (synchronized(waiting) { ticket == epoch }) {
                runCatching(request.action).onFailure { android.util.Log.e("GalaxyCapture", "Host unavailable", it) }
            }
        }
    }

    /** 重複アイコンの制御は任意機能なので、その契約だけが不一致でも録画機能は利用できる。 */
    internal fun requiredBindingsProven(bindings: Map<String, String?>): Boolean {
        var required = false
        for ((key, value) in bindings) {
            val owner = key.substringAfter(':').substringBefore('#').substringBefore('$')
            if (owner == "com.android.systemui.statusbar.phone.SamsungCastIconController") continue
            required = true
            if (value == null) return false
        }
        return required
    }

    fun provenTarget(loader: ClassLoader?): Boolean {
        if (!prepared) return false
        val data = group(loader)?.bindings ?: return false
        return requiredBindingsProven(data)
    }

    internal fun hasBinding(loader: ClassLoader, key: String): Boolean =
        group(loader)?.bindings?.get(key) != null

    private val owners = WeakHashMap<ClassLoader, Pair<Long, Group?>>()

    fun configure(context: Context) {
        if (context.packageName != DexKitConfig.MODULE_ID && context.packageName !in DexKitConfig.HOSTS) return
        synchronized(waiting) {
            if (configured) return
            configured = true
            DexRuntimeCache.configure(context)
            val ticket = epoch
            BackgroundExecutors.executeSafely(worker, {
                unregister()
                publish(ticket, emptyList(), false, true)
            }) { prepare(context, ticket) }
        }
    }

    private fun prepare(context: Context, ticket: Long) {
        var reviewed = false
        val initial = mutableListOf<Group>()
        for ((pkg, versions) in DexKitConfig.KNOWN_VERSIONS) {
            try {
                val metadata = context.packageManager.getPackageInfo(pkg, 0)
                val info = requireNotNull(metadata.applicationInfo)
                val version = metadata.longVersionCode
                if (pkg == context.packageName && version in versions) reviewed = true
                val bindings =
                    if (version in versions) emptyMap()
                    else DexKitConfig.CLASSES_BY_TARGET[pkg].orEmpty().associate { "C:$it" to null }
                initial += Group(listOf(info.sourceDir) + info.splitSourceDirs.orEmpty(), bindings)
            } catch (_: Exception) {
                // 未導入のパッケージは対象外とする。
            }
        }
        publish(ticket, initial, reviewed, false)
        val uri = Uri.parse("content://${DexKitConfig.MODULE_ID}.dexkit/ready")
        fun read(): Boolean =
            try {
                val result =
                    DexRuntimeCache.callUnstable(context, uri, "bindings", context.packageName, null)
                if (result?.getInt("moduleVersion") != BuildConfig.VERSION_CODE ||
                    !result.getBoolean("ready")
                ) false
                else {
                    val bytes = result.getByteArray("snapshot") ?: return false
                    val raw = GenerationStore.decode(bytes).bindings
                    val packages = raw.keys.map { it.substringBefore('|') }.distinct()
                    val groups = packages.map { pkg ->
                        val values =
                            raw.filterKeys { it.startsWith("$pkg|") }
                                .mapKeys { it.key.substringAfter('|') }
                        val paths =
                            (0 until (values["paths.count"]?.toInt() ?: 0)).map {
                                checkNotNull(values["paths.$it"])
                            }
                        Group(
                            paths,
                            values.filterKeys {
                                it.startsWith("C:") || it.startsWith("M:") || it.startsWith("F:")
                            },
                        )
                    }
                    publish(ticket, groups, reviewed, true)
                    true
                }
            } catch (_: Exception) {
                false
            }
        if (synchronized(waiting) { ticket != epoch } || read()) return
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                worker.execute {
                    if (readyObserver?.second === this && read()) unregister()
                }
            }
        }
        readyObserver = context to observer
        context.contentResolver.registerContentObserver(uri, false, observer)
        // 初回読み取りと監視登録の間に完了した場合を拾う。
        if (read()) unregister()
    }

    private fun group(loader: ClassLoader?): Group? {
        if (loader == null) return null
        val current = snapshot
        synchronized(owners) {
            owners[loader]
                ?.takeIf { it.first == current.epoch }
                ?.let {
                    check(it.second?.ambiguous != true) { "Ambiguous APK classloader" }
                    return it.second
                }
        }
        val text = loader.toString()
        val matches = current.groups.filter { it.paths.any { path -> text.contains(path) } }
        // 他のプラグインの同名クラスや曖昧なローダーは使わない。
        val found =
            if (matches.size > 1) Group(emptyList(), emptyMap(), true) else matches.singleOrNull()
        synchronized(owners) { owners[loader] = current.epoch to found }
        check(found?.ambiguous != true) { "Ambiguous APK classloader" }
        return found
    }

    fun findClass(name: String?, initialize: Boolean, loader: ClassLoader?): Class<*> {
        if (name == null) throw NullPointerException("name")
        if (name.startsWith("[")) {
            var dimensions = 0
            while (name.getOrNull(dimensions) == '[') dimensions++
            if (name.getOrNull(dimensions) == 'L' && name.endsWith(';')) {
                val component =
                    findClass(name.substring(dimensions + 1, name.length - 1), false, loader)
                return java.lang.reflect.Array.newInstance(component, *IntArray(dimensions))
                    .javaClass
            }
        }
        val existing =
            try {
                Class.forName(name, false, loader)
            } catch (_: ClassNotFoundException) {
                null
            }
        val requested = group(loader)
        val source =
            if (requested?.bindings?.containsKey("C:$name") == true) requested
            else existing?.let { group(it.classLoader) } ?: requested
        if (source != null) {
            val key = "C:$name"
            if (source.bindings.containsKey(key)) {
                val actual =
                    source.bindings[key]
                        ?: throw ClassNotFoundException("Unproven updated class: $name")
                val resolved = Class.forName(actual, false, loader)
                // 改名されたクラスだけ所属 APK を照合し、同名の共有依存は親への委譲を保つ。
                if (actual != name && group(resolved.classLoader) !== source) {
                    throw ClassNotFoundException("Updated class belongs to another APK: $name")
                }
                return if (initialize) Class.forName(actual, true, loader) else resolved
            }
        }
        if (existing != null) return if (initialize) Class.forName(name, true, loader) else existing
        val candidates =
            snapshot.groups
                .mapNotNull { candidate ->
                    val actual = candidate.bindings["C:$name"] ?: return@mapNotNull null
                    val type =
                        try {
                            Class.forName(actual, false, loader)
                        } catch (_: ClassNotFoundException) {
                            return@mapNotNull null
                        }
                    if (group(type.classLoader) !== candidate) null else type
                }
                .distinct()
        val type =
            candidates.singleOrNull()
                ?: throw ClassNotFoundException("Missing or ambiguous updated class: $name")
        return if (initialize) Class.forName(type.name, true, loader) else type
    }

    fun findClass(name: String?): Class<*> =
        findClass(name, true, DexSymbols::class.java.classLoader)

    fun findClass(name: String?, loader: ClassLoader?): Class<*> = findClass(name, false, loader)

    fun logicalName(type: Class<*>): String {
        if (!type.isArray) return group(type.classLoader)?.classes?.get(type.name) ?: type.name
        var component = type
        var dimensions = 0
        while (component.isArray) {
            dimensions++
            component = component.componentType!!
        }
        return if (component.isPrimitive) type.name
        else "[".repeat(dimensions) + "L" + logicalName(component) + ";"
    }

    private fun symbolType(type: Class<*>): String =
        if (type.isArray) symbolType(type.componentType!!) + "[]" else logicalName(type)

    private fun methodKey(owner: Class<*>, name: String, params: Array<out Class<*>?>): String =
        "M:${logicalName(owner)}#$name(${params.joinToString(",") { symbolType(it ?: throw NullPointerException("parameter type")) }})"

    private fun methodName(owner: Class<*>, name: String, params: Array<out Class<*>?>): String {
        val data = group(owner.classLoader)?.bindings ?: return name
        val key = methodKey(owner, name, params)
        return if (data.containsKey(key))
            data[key] ?: throw NoSuchMethodException("Unproven updated method: $key")
        else name
    }

    fun declaredMethod(owner: Class<*>, name: String?, vararg params: Class<*>?): Method =
        if (name == null) throw NullPointerException("name")
        else if (params.any { it == null }) owner.getDeclaredMethod(name, *params)
        else owner.getDeclaredMethod(methodName(owner, name, params), *params)

    fun publicMethod(owner: Class<*>, name: String?, vararg params: Class<*>?): Method {
        if (name == null) throw NullPointerException("name")
        if (params.any { it == null }) return owner.getMethod(name, *params)
        val visited = mutableSetOf<Class<*>>()
        val pending = java.util.ArrayDeque<Class<*>>()
        pending.add(owner)
        while (pending.isNotEmpty()) {
            val type = pending.removeFirst()
            if (!visited.add(type)) continue
            val actual = methodName(type, name, params)
            if (actual != name) return owner.getMethod(actual, *params)
            type.superclass?.let(pending::add)
            type.interfaces.forEach(pending::add)
        }
        return owner.getMethod(name, *params)
    }

    private fun fieldName(owner: Class<*>, name: String): String {
        val data = group(owner.classLoader)?.bindings ?: return name
        val key = "F:${logicalName(owner)}#$name"
        return if (data.containsKey(key))
            data[key] ?: throw NoSuchFieldException("Unproven updated field: $key")
        else name
    }

    fun declaredField(owner: Class<*>, name: String?): Field =
        if (name == null) throw NullPointerException("name")
        else owner.getDeclaredField(fieldName(owner, name))

    fun publicField(owner: Class<*>, name: String?): Field {
        if (name == null) throw NullPointerException("name")
        val visited = mutableSetOf<Class<*>>()
        fun translated(type: Class<*>): String? {
            if (!visited.add(type)) return null
            val actual = fieldName(type, name)
            if (actual != name) return actual
            for (contract in type.interfaces) translated(contract)?.let {
                return it
            }
            return type.superclass?.let(::translated)
        }
        translated(owner)?.let {
            return owner.getField(it)
        }
        return owner.getField(name)
    }

    /** 名前を変換した後のオーバーロード解決は呼び出し元に任せる。 */
    fun invocationName(owner: Class<*>, name: String, parameterCount: Int): String {
        var current: Class<*>? = owner
        while (current != null) {
            val group = group(current.classLoader)
            val names = group?.invocations?.get("M:${logicalName(current)}#$name#$parameterCount")
            if (names != null) {
                check(names.size == 1 && names.single() != null) {
                    "Unproven or ambiguous invocation"
                }
                return names.single()!!
            }
            current = current.superclass
        }
        return name
    }

    fun memberName(member: Member): String {
        val data = group(member.declaringClass.classLoader) ?: return member.name
        val prefix = if (member is Method) "M:" else "F:"
        val suffix =
            if (member is Method) "(${member.parameterTypes.joinToString(",") { symbolType(it) }})"
            else ""
        val legacy = data.members[prefix + member.declaringClass.name + "#" + member.name + suffix]
        check(legacy != "!ambiguous") { "Ambiguous updated member" }
        if (legacy != null) return legacy
        val key = prefix + logicalName(member.declaringClass) + "#" + member.name + suffix
        check(!data.bindings.containsKey(key) || data.bindings[key] != null) {
            "Unproven updated member"
        }
        return member.name
    }
}

fun Class<*>.compatibleDeclaredMethod(name: String?, vararg params: Class<*>?): Method =
    DexSymbols.declaredMethod(this, name, *params)

fun Class<*>.compatibleMethod(name: String?, vararg params: Class<*>?): Method =
    DexSymbols.publicMethod(this, name, *params)

fun Class<*>.compatibleDeclaredField(name: String?): Field = DexSymbols.declaredField(this, name)

fun Class<*>.compatibleField(name: String?): Field = DexSymbols.publicField(this, name)

fun ClassLoader.compatibleClass(name: String?): Class<*> = DexSymbols.findClass(name, false, this)

fun Class<*>.compatibleName(): String = DexSymbols.logicalName(this)

fun File.compatibleName(): String = name

fun java.lang.Thread.compatibleName(): String = name

fun java.lang.Package.compatibleName(): String = name

fun Member.compatibleName(): String = DexSymbols.memberName(this)
