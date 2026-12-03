package net.typho.vibrancy.util

import com.mojang.blaze3d.pipeline.TextureTarget

class ShadowMap(
    @JvmField
    val width: Int,
    @JvmField
    val height: Int,
    @JvmField
    val name: String
) : AutoCloseable {
    @JvmField
    val solid = TextureTarget("$name (solid)", width, height, true)
    var translucent: TextureTarget? = null
        set(value) {
            field?.destroyBuffers()
            field = value
        }

    fun translucentOrNew() = translucent ?: TextureTarget("$name (translucent)", width, height, true).also {
        translucentCount++
        translucent = it
    }

    companion object {
        var count = 0
            private set
        var translucentCount = 0
            private set
    }

    init {
        count++
    }

    override fun close() {
        count--
        solid.destroyBuffers()
        translucent?.let {
            it.destroyBuffers()
            translucentCount--
        }
    }
}