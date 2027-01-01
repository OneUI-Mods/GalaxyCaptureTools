package net.ryuya_dev.galaxycapture.compat

import net.ryuya_dev.galaxycapture.HookCompatibility
import java.io.File
import java.lang.reflect.Modifier
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.MethodData

/** 文字列と型の構造を照合し、候補が一意に決まる場合のみ採用する。 */
object DexKitEngine {
    fun explore(apk: File, profile: JSONObject): Map<String, String?> {
        DexKitNative.load()
        val exactApk =
            profile.getString("sha256") ==
                File(apk.path).inputStream().use { stream ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val bytes = ByteArray(65536)
                    while (true) {
                        val count = stream.read(bytes)
                        if (count < 0) break
                        digest.update(bytes, 0, count)
                    }
                    digest.digest().joinToString("") { "%02x".format(it) }
                }
        return DexKitBridge.create(apk.path).use { bridge ->
            bridge.setThreadNum(2)
            val output = linkedMapOf<String, String?>()
            val seeds = profile.getJSONArray("classes")
            val namedClasses = if (exactApk) emptyMap() else {
                (0 until seeds.length()).associate { index ->
                    val name = seeds.getJSONObject(index).getString("name")
                    name to bridge.getClassData(name)
                }
            }
            val exact = exactApk || (namedClasses.isNotEmpty() && (0 until seeds.length()).all { index ->
                val seed = seeds.getJSONObject(index)
                matchesNamedClass(seed, namedClasses[seed.getString("name")])
            })
            val classes = linkedMapOf<String, ClassData?>()
            for (i in 0 until seeds.length()) {
                val seed = seeds.getJSONObject(i)
                val original = seed.getString("name")
                val anchors = seed.strings("anchors")
                val found =
                    if (exact) namedClasses[original] ?: bridge.getClassData(original)
                    else if (anchors.size >= 2) {
                        bridge.findClass { matcher { usingStrings(anchors) } }.singleOrNull()
                    } else null
                classes[original] = found
                output["C:$original"] = found?.name
            }
            if (!exact) {
                // 未解決のクラスは、安定した名前とメソッド・フィールド合わせて二つ以上の契約を確認する。
                repeat(3) {
                    fun mappedType(type: String): String =
                        if (type.endsWith("[]")) mappedType(type.removeSuffix("[]")) + "[]"
                        else classes[type]?.name ?: type
                    for (i in 0 until seeds.length()) {
                        val seed = seeds.getJSONObject(i)
                        val name = seed.getString("name")
                        if (
                            classes[name] != null ||
                                !name.startsWith("com.") ||
                                !stableName(name.substringAfterLast('.').substringBefore('$'))
                        )
                            continue
                        val candidate = bridge.getClassData(name) ?: continue
                        val methods = seed.getJSONArray("methods")
                        val methodContracts =
                            (0 until methods.length()).count { index ->
                                val old = methods.getJSONObject(index)
                                val methodName = old.getString("name")
                                stableName(methodName) &&
                                    candidate.methods.count { actual ->
                                        actual.name == methodName &&
                                            actual.paramTypeNames ==
                                                old.strings("params").map(::mappedType) &&
                                            actual.returnTypeName ==
                                                mappedType(old.getString("returns")) &&
                                            Modifier.isStatic(actual.modifiers) ==
                                                old.getBoolean("static")
                                    } == 1
                            }
                        val proven =
                            hasFallbackContracts(methodContracts, seed.getJSONArray("fields"), ::mappedType) {
                                candidate.fields.map { FallbackField(it.name, it.typeName, it.modifiers) }
                            }
                        if (proven) {
                            classes[name] = candidate
                            output["C:$name"] = candidate.name
                        }
                    }
                }
                // 文字列のない内部クラスは、解決済みの所有者と継承関係から特定する。
                repeat(3) {
                    for (i in 0 until seeds.length()) {
                        val seed = seeds.getJSONObject(i)
                        val name = seed.getString("name")
                        if (classes[name] != null) continue
                        val parentType = seed.optString("super")
                        if (!(parentType.startsWith("android.") || parentType.startsWith("java.")))
                            continue
                        val candidates = linkedMapOf<String, ClassData>()
                        for (j in 0 until seeds.length()) {
                            val ownerSeed = seeds.getJSONObject(j)
                            val owner = classes[ownerSeed.getString("name")] ?: continue
                            val fields = ownerSeed.getJSONArray("fields")
                            if (
                                (0 until fields.length()).none {
                                    fields.getJSONObject(it).getString("type") == name
                                }
                            )
                                continue
                            for (field in owner.fields) {
                                val type = bridge.getClassData(field.typeName) ?: continue
                                if (type.superClass?.name != parentType) continue
                                val required = seed.getJSONArray("fields")
                                val sdkTypes =
                                    (0 until required.length())
                                        .map { required.getJSONObject(it).getString("type") }
                                        .filter {
                                            it.startsWith("android.") || it.startsWith("java.")
                                        }
                                        .groupingBy { it }
                                        .eachCount()
                                val available =
                                    type.fields.map { it.typeName }.groupingBy { it }.eachCount()
                                if (
                                    sdkTypes.isNotEmpty() &&
                                        sdkTypes.all { (key, count) ->
                                            (available[key] ?: 0) >= count
                                        }
                                )
                                    candidates[type.name] = type
                            }
                        }
                        val found = candidates.values.singleOrNull() ?: continue
                        classes[name] = found
                        output["C:$name"] = found.name
                    }
                }
                val collisions =
                    classes.entries
                        .filter { it.value != null }
                        .groupBy { it.value!!.name }
                        .values
                        .filter { it.size > 1 }
                for (group in collisions) for (entry in group) {
                    classes[entry.key] = null
                    output["C:${entry.key}"] = null
                }
            }
            fun mapped(type: String): String =
                if (type.endsWith("[]")) mapped(type.removeSuffix("[]")) + "[]"
                else classes[type]?.name ?: type
            val allMatched = linkedMapOf<String, MethodData>()
            for (i in 0 until seeds.length()) {
                val seed = seeds.getJSONObject(i)
                val original = seed.getString("name")
                val found = classes[original]
                val methods = seed.getJSONArray("methods")
                val matched = allMatched
                for (j in 0 until methods.length()) {
                    val method = methods.getJSONObject(j)
                    val key = method.getString("key")
                    val params = method.strings("params").map(::mapped)
                    val returns = mapped(method.getString("returns"))
                    val oldName = method.getString("name")
                    val anchors = method.strings("anchors")
                    val invokes = method.strings("invokes")
                    val ops = method.getString("ops")
                    val candidates =
                        found
                            ?.methods
                            ?.filter { candidate ->
                                candidate.paramTypeNames == params &&
                                    candidate.returnTypeName == returns &&
                                    Modifier.isStatic(candidate.modifiers) ==
                                        method.getBoolean("static") &&
                                    when {
                                        exact -> candidate.name == oldName
                                        anchors.isNotEmpty() ->
                                            candidate.usingStrings.containsAll(anchors)
                                        stableName(oldName) -> candidate.name == oldName
                                        ops.isNotEmpty() && invokes.isNotEmpty() ->
                                            opcodeHash(candidate) == ops &&
                                                candidate.invokes
                                                    .map { it.descriptor }
                                                    .containsAll(invokes)
                                        else -> false
                                    }
                            }
                            .orEmpty()
                    val candidate = candidates.singleOrNull()
                    output[key] = candidate?.name
                    if (candidate != null) matched[key] = candidate
                }
            }
            for (i in 0 until seeds.length()) {
                val seed = seeds.getJSONObject(i)
                val found = classes[seed.getString("name")]
                val fields = seed.getJSONArray("fields")
                for (j in 0 until fields.length()) {
                    val field = fields.getJSONObject(j)
                    val key = field.getString("key")
                    val oldName = field.getString("name")
                    val type = mapped(field.getString("type"))
                    val readers =
                        field.strings("readers").mapNotNull { allMatched[it]?.descriptor }.toSet()
                    val writers =
                        field.strings("writers").mapNotNull { allMatched[it]?.descriptor }.toSet()
                    val candidates =
                        found
                            ?.fields
                            ?.filter { candidate ->
                                candidate.typeName == type &&
                                    Modifier.isStatic(candidate.modifiers) ==
                                        field.getBoolean("static") &&
                                    if (exact || stableName(oldName)) candidate.name == oldName
                                    else
                                        (readers.isNotEmpty() || writers.isNotEmpty()) &&
                                            candidate.readers
                                                .map { it.descriptor }
                                                .containsAll(readers) &&
                                            candidate.writers
                                                .map { it.descriptor }
                                                .containsAll(writers)
                            }
                            .orEmpty()
                    output[key] = candidates.singleOrNull()?.name
                }
            }
            if (!exact && profile.getString("package") == "com.samsung.android.app.smartcapture") {
                recoverPickerBindings(bridge, profile.getInt("sdk"), output)
            }
            output
        }
    }

    internal data class FallbackField(val name: String, val typeName: String, val modifiers: Int)

    /** メソッドだけで確定できない場合は、名前・型・静的属性が一意に一致するフィールドも数える。 */
    internal fun hasFallbackContracts(
        methodContracts: Int,
        fields: JSONArray,
        mappedType: (String) -> String,
        candidateFields: () -> List<FallbackField>,
    ): Boolean {
        if (methodContracts >= 2) return true
        if (methodContracts + fields.length() < 2) return false
        val candidates = candidateFields()
        val fieldContracts =
            (0 until fields.length()).count { index ->
                val old = fields.getJSONObject(index)
                val fieldName = old.getString("name")
                if (!stableName(fieldName)) return@count false
                val type = mappedType(old.getString("type"))
                val isStatic = old.getBoolean("static")
                candidates.count { actual ->
                    actual.name == fieldName && actual.typeName == type &&
                        Modifier.isStatic(actual.modifiers) == isStatic
                } == 1
            }
        return methodContracts + fieldContracts >= 2
    }

    private fun recoverPickerBindings(bridge: DexKitBridge, sdk: Int, output: MutableMap<String, String?>) {
        // 無関係なメソッドを避け、純正ダイアログが生成して呼び出すビルダーに限定する。
        val controller = bridge.getClassData(
            "com.samsung.android.app.smartcapture.screenrecorder.ScreenRecorderController"
        ) ?: return
        val popup = controller.methods.singleOrNull {
            it.name == "showSoundSettingSuggestionPopup" && it.paramTypeNames.isEmpty() &&
                it.returnTypeName == "void" && !Modifier.isStatic(it.modifiers)
        } ?: return
        val calls = popup.invokes.distinctBy { it.descriptor }
        val factory = calls.singleOrNull {
            it.paramTypeNames.isEmpty() &&
                it.returnTypeName == "androidx.appcompat.app.AlertDialog" &&
                Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers)
        } ?: return
        val owner = factory.declaredClassName
        val constructor = calls.singleOrNull {
            it.declaredClassName == owner && it.name == "<init>" &&
                it.paramTypeNames == listOf("android.content.Context", "int") &&
                it.returnTypeName == "void" && Modifier.isPublic(it.modifiers)
        } ?: return
        val writes = constructor.usingFields.filter { it.usingType.isWrite() }
            .map { it.field.descriptor }.toSet()
        val popupReads = popup.usingFields.filter { it.usingType.isRead() }
            .map { it.field.descriptor }.toSet()
        val storage =
            factory.usingFields.filter { it.usingType.isRead() }.map { it.field }
                .distinctBy { it.descriptor }.singleOrNull {
                    it.declaredClassName == owner && it.typeName == "java.lang.Object" &&
                        !Modifier.isStatic(it.modifiers) &&
                        it.descriptor in writes && it.descriptor in popupReads
                } ?: return

        bindPicker(sdk, output, owner, factory.name, storage.name)
    }

    /** 同じ SDK の選択画面が参照するキーだけを、既存の解決結果と矛盾しない場合にまとめて補完する。 */
    internal fun bindPicker(
        sdk: Int,
        output: MutableMap<String, String?>,
        owner: String,
        factory: String,
        storage: String,
    ) {
        val binding = HookCompatibility.samsungDialog(sdk) ?: return
        val proven = mapOf(
            binding.classKey to owner,
            binding.factoryKey to factory,
            binding.storageKey to storage,
        )
        if (
            proven.keys.any { it !in output } ||
                proven.any { (key, value) -> output[key]?.let { it != value } == true } ||
                output.any { (key, value) -> key.startsWith("C:") && key != binding.classKey && value == owner }
        ) return
        output.putAll(proven)
    }

    private fun matchesNamedClass(seed: JSONObject, candidate: ClassData?): Boolean {
        if (candidate == null) return false
        val parent = candidate.superClass?.name
        if (parent != null && parent != seed.optString("super")) return false
        val methods = seed.getJSONArray("methods")
        val fields = seed.getJSONArray("fields")
        return (0 until methods.length()).all { index ->
            val expected = methods.getJSONObject(index)
            val parameters = expected.strings("params")
            candidate.methods.count {
                it.name == expected.getString("name") && it.paramTypeNames == parameters &&
                    it.returnTypeName == expected.getString("returns") &&
                    Modifier.isStatic(it.modifiers) == expected.getBoolean("static")
            } == 1
        } && (0 until fields.length()).all { index ->
            val expected = fields.getJSONObject(index)
            candidate.fields.count {
                it.name == expected.getString("name") && it.typeName == expected.getString("type") &&
                    Modifier.isStatic(it.modifiers) == expected.getBoolean("static")
            } == 1
        }
    }

    private val numberedName = Regex("[a-zA-Z]\\d+")

    private fun stableName(name: String): Boolean =
        name.length >= 4 && name.any { it.isLowerCase() } && !numberedName.matches(name)

    fun opcodeHash(method: MethodData): String =
        if (method.opCodes.size < 8) ""
        else GenerationStore.digest(method.opCodes.joinToString(","))

    fun JSONObject.strings(key: String): List<String> =
        getJSONArray(key).let { array -> (0 until array.length()).map { array.getString(it) } }
}
