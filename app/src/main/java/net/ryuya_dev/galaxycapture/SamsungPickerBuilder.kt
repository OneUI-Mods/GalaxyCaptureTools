package net.ryuya_dev.galaxycapture

import android.app.Dialog
import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import net.ryuya_dev.galaxycapture.compat.DexSymbols
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** The recording-target picker only depends on Samsung's dialog factory and its own fields. */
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
        fun bind(
            binding: HookCompatibility.SamsungDialog,
            loader: ClassLoader,
            parent: Dialog,
            context: Context,
            theme: Int,
        ): SamsungPickerBuilder {
            val builderType =
                try {
                    DexSymbols.findClass(binding.builderClass, false, loader)
                } catch (_: ClassNotFoundException) {
                    // The host-wide profile may fail on symbols that the picker never calls.
                    Class.forName(binding.builderClass, false, loader).also {
                        check(it.classLoader === loader)
                    }
                }
            val dialogType = Class.forName("androidx.appcompat.app.AlertDialog", false, loader)
            check(dialogType.isInstance(parent))

            fun returnsDialog(method: Method) =
                method.parameterCount == 0 && method.returnType == dialogType &&
                    !Modifier.isStatic(method.modifiers)

            val factory =
                builderType.declaredMethods.singleOrNull {
                    Modifier.isPublic(it.modifiers) && returnsDialog(it)
                } ?: DexSymbols.declaredMethod(builderType, binding.createMethod).also {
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
