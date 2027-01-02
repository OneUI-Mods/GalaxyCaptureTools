package net.ryuya_dev.galaxycapture

import kotlin.jvm.JvmRecord
import kotlin.jvm.JvmStatic

/** 権限の例外は同じ Binder スレッド上の一度の AudioService 登録処理に限る。 */
object CallAudioPermissionScope {
    private val current: ThreadLocal<CallAudioPermissionScope.Grant?> =
        ThreadLocal<CallAudioPermissionScope.Grant?>()

    @JvmStatic
    fun current(): Grant? = current.get()

    @JvmStatic
    fun enter(next: CallAudioPermissionScope.Grant?): CallAudioPermissionScope.Grant? {
        val previous = current()
        CallAudioPermissionScope.restore(next)
        return previous
    }

    @JvmStatic
    fun restore(grant: CallAudioPermissionScope.Grant?) {
        if (grant == null) CallAudioPermissionScope.current.remove()
        else CallAudioPermissionScope.current.set(grant)
    }

    @JvmStatic
    fun allows(service: Any?, uid: Int, permission: String?): Boolean {
        val grant = current()
        return grant != null &&
            grant.service === service &&
            grant.uid == uid &&
            CallAudioPolicy.PERMISSION == permission
    }

    @JvmRecord
    data class Grant(val service: Any?, val uid: Int) {
        override fun toString(): String = "Grant[service=$service, uid=$uid]"
    }
}
