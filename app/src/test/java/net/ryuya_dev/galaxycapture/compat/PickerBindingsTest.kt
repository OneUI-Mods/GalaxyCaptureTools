package net.ryuya_dev.galaxycapture.compat

import net.ryuya_dev.galaxycapture.HookCompatibility
import net.ryuya_dev.galaxycapture.SamsungPickerBuilder
import org.junit.Assert.assertEquals
import org.junit.Test

class PickerBindingsTest {
    private val android16 = requireNotNull(HookCompatibility.samsungDialog(36))
    private val android17 = requireNotNull(HookCompatibility.samsungDialog(37))
    private val expected16 = mapOf("C:M4.c" to "new.Builder", "M:M4.c#f()" to "create", "F:M4.c#b" to "params")
    private val expected17 = mapOf(
        "C:androidx.recyclerview.widget.g2" to "new.Builder",
        "M:androidx.recyclerview.widget.g2#h()" to "create",
        "F:androidx.recyclerview.widget.g2#b" to "params",
    )

    @Test
    fun renamedBuilderResolvesAllThreeKeysForEachSdk() {
        for ((sdk, expected) in listOf(36 to expected16, 37 to expected17)) {
            val output = expected.keys.associateWith<String, String?> { null }.toMutableMap()
            DexKitEngine.bindPicker(sdk, output, "new.Builder", "create", "params")
            assertEquals(expected, output)
            val binding = requireNotNull(HookCompatibility.samsungDialog(sdk))
            val selected = SamsungPickerBuilder.resolvedBinding(binding) { output[it] != null }
            assertEquals("new.Builder", output[selected.classKey])
            assertEquals("create", output[selected.factoryKey])
            assertEquals("params", output[selected.storageKey])
        }
    }

    @Test
    fun incompleteOrConflictingProofDoesNotOverwriteAnyKeys() {
        val empty = expected16.keys.associateWith<String, String?> { null }
        for (input in listOf(
            empty - "F:M4.c#b",
            empty + ("M:M4.c#f()" to "other"),
            empty + ("C:another.Owner" to "new.Builder"),
            expected17.keys.associateWith<String, String?> { null },
        )) {
            val output = input.toMutableMap()
            DexKitEngine.bindPicker(36, output, "new.Builder", "create", "params")
            assertEquals(input, output)
        }
    }

    @Test
    fun alternateBindingRequiresCompleteProofAndCannotReplaceResolvedAndroid16() {
        assertEquals(android17, SamsungPickerBuilder.resolvedBinding(android16, expected17::containsKey))
        for (key in expected17.keys) {
            assertEquals(android16, SamsungPickerBuilder.resolvedBinding(android16, (expected17 - key)::containsKey))
        }
        assertEquals(android16, SamsungPickerBuilder.resolvedBinding(android16) { true })
        assertEquals(android17, SamsungPickerBuilder.resolvedBinding(android17, expected16::containsKey))
    }
}
