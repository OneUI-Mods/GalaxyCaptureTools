package net.ryuya_dev.galaxycapture

import android.app.Dialog
import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import net.ryuya_dev.galaxycapture.compat.DexSymbols
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 録画対象の選択に必要な純正ダイアログの生成処理とフィールドだけを照合する。 */
internal class SamsungPickerBuilder private constructor(
    val context: Context,
    private val builder: Any,
    private val factory: Method,
    private val params: Any,
    private val title: Field,
    private val negativeButton: Field,
    private val customView: Field,
) {
    fun create(title: CharSequence, back: CharSequence, content: View): Dialog {
        this.title.set(params, title)
        negativeButton.set(params, back)
        customView.set(params, content)
        return factory.invoke(builder) as Dialog
    }

    companion object {
        /** Android 16 のキーが未解決で、同じ APK に別名の登録が全て揃っている場合だけ補う。 */
        internal fun resolvedBinding(
            binding: HookCompatibility.SamsungDialog,
            proven: (String) -> Boolean,
        ): HookCompatibility.SamsungDialog {
            if (binding.builderClass != Android16Hooks.DIALOG_BUILDER || proven(binding.classKey)) return binding
            val alternate = requireNotNull(HookCompatibility.samsungDialog(37))
            return if (proven(alternate.classKey) && proven(alternate.factoryKey) && proven(alternate.storageKey))
                alternate
            else binding
        }

        fun bind(
            binding: HookCompatibility.SamsungDialog,
            loader: ClassLoader,
            parent: Dialog,
            context: Context,
            theme: Int,
        ): SamsungPickerBuilder {
            val resolved = resolvedBinding(binding) { DexSymbols.hasBinding(loader, it) }
            val (builderType, createMethod) =
                try {
                    DexSymbols.findClass(resolved.builderClass, false, loader) to resolved.createMethod
                } catch (_: ClassNotFoundException) {
                    // 選択画面で使わないシンボルの不一致に備え、元の SDK の既知名だけを直接確認する。
                    val original = Class.forName(binding.builderClass, false, loader)
                    check(original.classLoader === loader)
                    original to binding.createMethod
                }
            val dialogType = Class.forName("androidx.appcompat.app.AlertDialog", false, loader)
            check(dialogType.isInstance(parent))

            fun returnsDialog(method: Method) =
                method.parameterCount == 0 && method.returnType == dialogType &&
                    !Modifier.isStatic(method.modifiers)

            val factory =
                builderType.declaredMethods.singleOrNull {
                    Modifier.isPublic(it.modifiers) && returnsDialog(it)
                } ?: DexSymbols.declaredMethod(builderType, createMethod).also {
                    check(returnsDialog(it))
                    it.isAccessible = true
                }
            val storage = field(builderType, "b", Any::class.java)
            val builder = builderType.getConstructor(Context::class.java, Int::class.javaPrimitiveType)
                .newInstance(context, theme)
            val params = checkNotNull(storage.get(builder))
            val paramsType = params.javaClass
            val themed = field(paramsType, "a", ContextThemeWrapper::class.java).get(params) as Context
            return SamsungPickerBuilder(
                themed,
                builder,
                factory,
                params,
                field(paramsType, "d", CharSequence::class.java, writable = true),
                field(paramsType, "i", CharSequence::class.java, writable = true),
                field(paramsType, "o", View::class.java, writable = true),
            )
        }

        private fun field(owner: Class<*>, name: String, type: Class<*>, writable: Boolean = false): Field {
            val field =
                try {
                    DexSymbols.declaredField(owner, name)
                } catch (_: NoSuchFieldException) {
                    owner.getDeclaredField(name)
                }
            check(field.type == type && !Modifier.isStatic(field.modifiers))
            check(!writable || !Modifier.isFinal(field.modifiers))
            return field.apply { isAccessible = true }
        }
    }
}
