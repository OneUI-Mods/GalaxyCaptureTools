package net.ryuya_dev.galaxycapture

import android.app.Application
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions

class CaptureApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FrameworkServiceConnection.register(this)
        val options =
            DynamicColorsOptions.Builder()
                .setPrecondition { _, _ -> isMaterialYouEnabled(this) }
                .build()
        DynamicColors.applyToActivitiesIfAvailable(this, options)
    }
}
