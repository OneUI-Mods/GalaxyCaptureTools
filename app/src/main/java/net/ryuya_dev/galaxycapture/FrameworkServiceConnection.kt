package net.ryuya_dev.galaxycapture

import android.content.Context
import android.util.Log
import net.ryuya_dev.galaxycapture.compat.DexSymbols
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.atomic.AtomicBoolean

/** フレームワークへの接続時に起動保護の解除世代を同期する。 */
object FrameworkServiceConnection {
    private const val TAG = "OneUIModsBinder"
    private val registered = AtomicBoolean()
    private val worker by lazy {
        BackgroundExecutors.serial("XposedServiceMetadata", daemon = true)
    }

    @Volatile private var connected: XposedService? = null

    fun publishReset(context: Context) {
        val app = context.applicationContext
        worker.execute {
            val service = connected ?: return@execute
            runCatching {
                val epoch = app.getSharedPreferences("config", Context.MODE_PRIVATE)
                    .getLong(CrashGuard.RESET_EPOCH, CrashGuard.INITIAL_EPOCH)
                if (epoch > CrashGuard.INITIAL_EPOCH) {
                    val remote = service.getRemotePreferences(CrashGuard.REMOTE_GROUP)
                    check(remote.edit().putLong(CrashGuard.RESET_EPOCH, epoch).commit())
                }
            }.onFailure { Log.w(TAG, "Guard reset sync unavailable", it) }
        }
    }

    fun register(context: Context) {
        DexSymbols.configure(context)
        if (!registered.compareAndSet(false, true)) return
        val applicationId = context.packageName
        XposedServiceHelper.registerListener(
            object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(service: XposedService) {
                    // サービスの応答を妨げないよう、通信は直列ワーカーに任せる。
                    connected = service
                    publishReset(context)
                    worker.execute {
                        try {
                            val api = service.apiVersion
                            val framework = service.frameworkName
                            val version = service.frameworkVersionCode
                            Log.i(
                                TAG,
                                "CONNECTED $applicationId api=$api framework=$framework version=$version",
                            )
                        } catch (error: RuntimeException) {
                            Log.w(TAG, "METADATA_UNAVAILABLE $applicationId", error)
                        }
                    }
                }

                override fun onServiceDied(service: XposedService) {
                    if (connected === service) connected = null
                    Log.w(TAG, "DISCONNECTED $applicationId")
                }
            },
        )
    }
}
