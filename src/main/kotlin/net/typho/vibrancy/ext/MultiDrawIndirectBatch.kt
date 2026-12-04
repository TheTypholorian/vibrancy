package net.typho.vibrancy.ext

import net.caffeinemc.mods.sodium.api.memory.MemoryIntrinsics
import org.lwjgl.system.MemoryUtil

class MultiDrawIndirectBatch(
    capacity: Int
) : AutoCloseable {
    companion object {
        @JvmStatic
        fun setElementCount(ptr: Long, elementCount: Int) = MemoryIntrinsics.putInt(ptr, elementCount)

        @JvmStatic
        fun setInstanceCount(ptr: Long, instanceCount: Int) = MemoryIntrinsics.putInt(ptr + 4, instanceCount)

        @JvmStatic
        fun setFirstIndex(ptr: Long, firstIndex: Int) = MemoryIntrinsics.putInt(ptr + 8, firstIndex)

        @JvmStatic
        fun setBaseVertex(ptr: Long, baseVertex: Int) = MemoryIntrinsics.putInt(ptr + 12, baseVertex)

        @JvmStatic
        fun setBaseInstance(ptr: Long, baseInstance: Int) = MemoryIntrinsics.putInt(ptr + 16, baseInstance)
    }

    @JvmField
    val ptr = MemoryUtil.nmemAlloc(20L * capacity)
    @JvmField
    var size = 0

    fun clear() {
        size = 0
    }

    fun getPointer(index: Int) = ptr + 20L * index

    fun currentPointer() = getPointer(size)

    fun put(
        elementCount: Int,
        instanceCount: Int,
        firstIndex: Int,
        baseVertex: Int,
        baseInstance: Int
    ) {
        val ptr = currentPointer()
        setElementCount(ptr, elementCount)
        setInstanceCount(ptr, instanceCount)
        setFirstIndex(ptr, firstIndex)
        setBaseVertex(ptr, baseVertex)
        setBaseInstance(ptr, baseInstance)
        size++
    }

    fun isEmpty() = size == 0

    override fun close() {
        MemoryUtil.nmemFree(ptr)
    }
}