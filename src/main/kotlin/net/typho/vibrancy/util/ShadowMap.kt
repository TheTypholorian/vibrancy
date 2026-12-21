package net.typho.vibrancy.util

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import net.typho.vibrancy.storage.RaytracedLight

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

        @JvmField
        val emptyBlockMap = TextureTarget("Empty block shadow map", RaytracedLight.TEXTURE_SIZE * 6, RaytracedLight.TEXTURE_SIZE, true)

        init {
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                emptyBlockMap.colorTexture!!,
                0xFFFFFF00.toInt(), // set to (1, 1, 1, 0) for translucent textures, since the equation is mix(light.rgb * shadow.rgb, light.rgb, shadow.a)
                emptyBlockMap.depthTexture!!,
                1.0
            )
        }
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