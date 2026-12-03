package net.ryuya_dev.galaxycapture

import android.content.Context
import android.content.DialogInterface
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SamsungPickerBuilderTest {
    @Test
    fun selectsRenamedFactoryAndBuildsThePicker() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            screen.onActivity { activity ->
                val parent = AlertDialog.Builder(activity).create()
                val picker = SamsungPickerBuilder.bind(
                    HookCompatibility.SamsungDialog(RenamedBuilder::class.java.name, "oldFactory"),
                    javaClass.classLoader!!,
                    parent,
                    activity,
                    androidx.appcompat.R.style.Theme_AppCompat_Light_Dialog_Alert,
                )
                val content = TextView(picker.context).apply {
                    id = View.generateViewId()
                    text = "Target list"
                }
                val dialog = picker.create("Choose target", "Back to recording", content) as AlertDialog
                dialog.show()
                try {
                    assertNotNull(dialog.findViewById<TextView>(content.id))
                    assertEquals(
                        "Back to recording",
                        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).text.toString(),
                    )
                } finally {
                    dialog.dismiss()
                }
            }
        }
    }

    @Test
    fun rejectsBuilderWithAReadOnlyContentField() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            screen.onActivity { activity ->
                val parent = AlertDialog.Builder(activity).create()
                assertThrows(IllegalStateException::class.java) {
                    SamsungPickerBuilder.bind(
                        HookCompatibility.SamsungDialog(ReadOnlyContentBuilder::class.java.name, "oldFactory"),
                        javaClass.classLoader!!,
                        parent,
                        activity,
                        androidx.appcompat.R.style.Theme_AppCompat_Light_Dialog_Alert,
                    )
                }
            }
        }
    }

    class RenamedBuilder(context: Context, theme: Int) {
        @JvmField val b: Any = Params(context, theme)

        fun renamed(): AlertDialog {
            val params = b as Params
            return AlertDialog.Builder(params.a)
                .setTitle(params.d)
                .setNegativeButton(params.i, null)
                .setView(params.o)
                .create()
        }

        class Params(context: Context, theme: Int) {
            @JvmField val a = ContextThemeWrapper(context, theme)
            @JvmField var d: CharSequence? = null
            @JvmField var i: CharSequence? = null
            @JvmField var o: View? = null
        }
    }

    class ReadOnlyContentBuilder(context: Context, theme: Int) {
        @JvmField val b: Any = Params(context, theme)

        fun renamed(): AlertDialog = AlertDialog.Builder((b as Params).a).create()

        class Params(context: Context, theme: Int) {
            @JvmField val a = ContextThemeWrapper(context, theme)
            @JvmField var d: CharSequence? = null
            @JvmField var i: CharSequence? = null
            @JvmField val o: View? = null
        }
    }
}
