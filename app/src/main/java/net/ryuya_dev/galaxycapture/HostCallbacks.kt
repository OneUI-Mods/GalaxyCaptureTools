package net.ryuya_dev.galaxycapture

import net.ryuya_dev.galaxycapture.compat.compatibleName
import net.ryuya_dev.galaxycapture.hook.Hooks
import java.lang.Boolean as JavaBoolean
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.jvm.JvmStatic
import kotlin.math.log

/* Host callback method names may be obfuscated; Object methods are the only name dispatch. */
object HostCallbacks {
    internal fun findSetter(
        owner: Class<*>,
        name: String,
        callbackReturn: Class<*>,
        vararg callbackParameters: Class<*>,
    ): Method? = owner.methods.singleOrNull { setter ->
        setter.name == name && !Modifier.isStatic(setter.modifiers) &&
            setter.returnType == Void.TYPE && setter.parameterTypes.singleOrNull()?.let { callback ->
                callback.isInterface && callback.classLoader === owner.classLoader &&
                    callback.methods.filter { Modifier.isAbstract(it.modifiers) }.singleOrNull()?.let {
                        it.returnType == callbackReturn &&
                            it.parameterTypes.contentEquals(callbackParameters)
                    } == true
            } == true
    }

    @JvmStatic
    fun create(loader: ClassLoader?, type: Class<*>?, handler: InvocationHandler): Any? {
        return Proxy.newProxyInstance(
            loader,
            arrayOf<Class<*>?>(type),
            InvocationHandler { proxy: Any?, method: Method?, args: Array<Any?>? ->
                if (method!!.getDeclaringClass() == Any::class.java) {
                    return@InvocationHandler when (method!!.compatibleName()) {
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> proxy === args!![0]
                        else -> "GalaxyCapture settings listener"
                    }
                }
                try {
                    return@InvocationHandler handler.invoke(proxy, method, args)
                } catch (error: Throwable) {
                    Hooks.log("GalaxyCapture settings callback: " + error)
                    return@InvocationHandler if (
                        method!!.getReturnType() == Boolean::class.javaPrimitiveType
                    )
                        JavaBoolean.FALSE
                    else null
                }
            },
        )
    }
}
