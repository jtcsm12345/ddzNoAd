package com.kgg.hlddz.hook

import java.lang.reflect.Method

internal object ReflectUtils {

    /**
     * 按方法名 + 参数个数在对象类及其父类中查找并调用方法。
     * 找不到或调用失败时返回 null，不向宿主进程抛出异常。
     */
    fun invoke(target: Any, name: String, vararg args: Any?): Any? {
        val method = findMethod(target.javaClass, name, args.size) ?: return null
        return runCatching {
            method.isAccessible = true
            method.invoke(target, *args)
        }.getOrNull()
    }

    private fun findMethod(start: Class<*>, name: String, paramCount: Int): Method? {
        var clazz: Class<*>? = start
        while (clazz != null && clazz != Any::class.java) {
            clazz.declaredMethods.firstOrNull {
                it.name == name && it.parameterCount == paramCount
            }?.let { return it }
            clazz = clazz.superclass
        }
        return null
    }
}
