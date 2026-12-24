package net.typho.vibrancy

import sun.misc.Unsafe
import java.lang.reflect.Modifier

// why oh why do I have to do this
object UnsafeUtil {
    @JvmField
    val unsafe = getUnsafe()

    private fun getUnsafe(): Unsafe {
        for (field in Unsafe::class.java.declaredFields) {
            if (field.type != Unsafe::class.java) {
                continue
            }

            val modifiers = field.modifiers
            if (!(Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers))) {
                continue
            }

            try {
                field.setAccessible(true)
                return field.get(null) as Unsafe
            } catch (ignored: Exception) {
            }

            break
        }

        throw UnsupportedOperationException("Vibrancy requires sun.misc.Unsafe to be available.")
    }

    inline fun <reified T> create(vararg fields: Pair<String, Any?>) = create(T::class.java, mapOf(*fields))

    @Suppress("DEPRECATION", "REMOVAL", "UNCHECKED_CAST")
    @JvmStatic
    fun <T> create(cls: Class<T>, fields: Map<String, Any?>): T {
        val instance = unsafe.allocateInstance(cls) as T

        for ([name, value] in fields) {
            val field = cls.getDeclaredField(name)
            val offset = unsafe.objectFieldOffset(field)

            when (value) {
                is Byte -> unsafe.putByte(instance, offset, value)
                is Short -> unsafe.putShort(instance, offset, value)
                is Char -> unsafe.putChar(instance, offset, value)
                is Int -> unsafe.putInt(instance, offset, value)
                is Long -> unsafe.putLong(instance, offset, value)
                is Float -> unsafe.putFloat(instance, offset, value)
                is Double -> unsafe.putDouble(instance, offset, value)
                else -> unsafe.putObject(instance, offset, value)
            }
        }

        return instance
    }
}