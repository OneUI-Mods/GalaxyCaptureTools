package net.ryuya_dev.galaxycapture

import android.app.Application
import com.google.android.material.color.DynamicColors

class CaptureApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FrameworkServiceConnection.register(this)
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
