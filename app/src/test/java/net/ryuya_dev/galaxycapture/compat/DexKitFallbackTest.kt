package net.ryuya_dev.galaxycapture.compat

import java.lang.reflect.Modifier
import net.ryuya_dev.galaxycapture.compat.DexKitEngine.FallbackField
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DexKitFallbackTest {
    private val readSize = FallbackField("readSize", "int[]", 0)
    private val shortData = FallbackField("shortDataArr", "short[][]", 0)
    private val audioFields = listOf(readSize, shortData)

    private fun contracts(vararg fields: FallbackField) =
        JSONArray().apply {
            for (field in fields) {
                put(
                    JSONObject()
                        .put("name", field.name)
                        .put("type", field.typeName)
                        .put("static", Modifier.isStatic(field.modifiers))
                )
            }
        }

    private fun matches(
        fields: JSONArray,
        candidates: List<FallbackField>,
        methodContracts: Int = 0,
        mappedType: (String) -> String = { it },
    ) = DexKitEngine.hasFallbackContracts(methodContracts, fields, mappedType) { candidates }

    @Test
    fun audioBufferResolvesWithoutAnchorsOrMethodsInBothBundledProfiles() {
        val json = javaClass.getResourceAsStream("/oneui-dexkit-profiles.json")!!
            .bufferedReader().use { it.readText() }
        val profiles = JSONObject(json).getJSONArray("profiles")
        val name = "com.samsung.android.app.smartcapture.screenrecorder.recorder.core.AudioBuffer"
        val versions = mutableSetOf<Long>()
        for (index in 0 until profiles.length()) {
            val profile = profiles.getJSONObject(index)
            if (profile.getString("package") != "com.samsung.android.app.smartcapture") continue
            val classes = profile.getJSONArray("classes")
            val seed = (0 until classes.length()).map { classes.getJSONObject(it) }
                .single { it.getString("name") == name }
            assertEquals(0, seed.getJSONArray("anchors").length())
            assertEquals(0, seed.getJSONArray("methods").length())
            val fields = seed.getJSONArray("fields")
            assertEquals(2, fields.length())
            assertTrue(matches(fields, audioFields))
            versions += profile.getLong("versionCode")
        }
        assertTrue(versions.containsAll(listOf(617609000L, 624429000L)))
    }

    @Test
    fun missingRenamedMismatchedOrAmbiguousFieldCannotProveClass() {
        val fields = contracts(readSize, shortData)
        val invalidCandidates =
            listOf(
                listOf(readSize),
                listOf(readSize, shortData.copy(name = "otherData")),
                listOf(readSize, shortData.copy(typeName = "short[]")),
                listOf(readSize, shortData.copy(modifiers = Modifier.STATIC)),
                listOf(readSize, shortData, shortData),
            )
        for (candidates in invalidCandidates) {
            assertFalse(candidates.toString(), matches(fields, candidates))
        }
    }

    @Test
    fun oneFieldOrMatchingObfuscatedNamesAreInsufficient() {
        assertFalse(matches(contracts(readSize), audioFields))
        val first = readSize.copy(name = "a")
        val second = shortData.copy(name = "b")
        assertFalse(matches(contracts(first, second), listOf(first, second)))
    }

    @Test
    fun methodContractsStandAloneOrCombineWithMappedFieldType() {
        assertTrue(DexKitEngine.hasFallbackContracts(2, JSONArray(), { it }) { error("フィールド参照は不要") })
        val fields = contracts(readSize.copy(typeName = "com.example.Old[]"))
        val actual = listOf(readSize.copy(typeName = "com.example.New[]"))
        assertTrue(matches(fields, actual, methodContracts = 1) { it.replace("Old", "New") })
        assertFalse(matches(fields, actual, methodContracts = 1))
    }
}
