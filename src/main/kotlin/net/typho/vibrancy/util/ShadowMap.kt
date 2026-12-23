package net.typho.vibrancy.util

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import net.typho.vibrancy.storage.RaytracedLight
import org.joml.Vector4f

class ShadowMap(
    @JvmField
    val width: Int,
    @JvmField
    val height: Int,
    @JvmField
    val usage: Int,
    @JvmField
    val depthFormat: GpuFormat,
    @JvmField
    val name: String
) : AutoCloseable {
    @JvmField
    val solid = VibrancyTextureTarget("$name (solid)", width, height, true, GpuFormat.RGBA8_UNORM, depthFormat, usage)
    var translucent: TextureTarget? = null
        set(value) {
            field?.destroyBuffers()
            field = value
        }

    fun translucentOrNew() = translucent ?: TextureTarget("$name (translucent)", width, height, true, GpuFormat.RGBA8_UNORM).also {
        translucentCount++
        translucent = it
    }

    companion object {
        var count = 0
            private set
        var translucentCount = 0
            private set

        @JvmField
        val emptyBlockMap = TextureTarget("Empty block shadow map", RaytracedLight.TEXTURE_SIZE * 6, RaytracedLight.TEXTURE_SIZE, true, GpuFormat.RGBA8_UNORM)

        init {
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                emptyBlockMap.colorTexture!!,
                Vector4f(1f, 1f, 1f, 0f), // set to (1, 1, 1, 0) for translucent textures, since the equation is mix(light.rgb * shadow.rgb, light.rgb, shadow.a)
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