package net.typho.vibrancy.util

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.GpuSampler
import com.mojang.blaze3d.textures.GpuTexture
import net.typho.vibrancy.storage.RaytracedLight
import org.joml.Vector4f

abstract class ShadowMap<T : RenderTarget>(
    @JvmField
    val width: Int,
    @JvmField
    val height: Int,
    @JvmField
    val translucentWidth: Int,
    @JvmField
    val translucentHeight: Int,
    @JvmField
    val usage: Int,
    @JvmField
    val name: String
) : AutoCloseable {
    @JvmField
    val solid = create("$name (solid)", width, height, usage, false)
    var translucent: T? = null
        set(value) {
            field?.destroyBuffers()
            field = value
        }

    protected abstract fun create(name: String, width: Int, height: Int, usage: Int, color: Boolean): T

    fun translucentOrNew() = translucent ?: create("$name (translucent)", translucentWidth, translucentHeight, usage, true).also {
        translucentCount++
        translucent = it
    }

    fun bind(pass: RenderPass, name: String, sampler: GpuSampler) {
        pass.bindTexture(name, solid.depthTextureView!!, sampler)
        val translucent = translucent ?: empty
        pass.bindTexture("${name}TranslucentColor", translucent.colorTextureView!!, sampler)
        pass.bindTexture("${name}TranslucentDepth", translucent.depthTextureView!!, sampler)
    }

    class Cube(
        width: Int,
        translucentWidth: Int,
        usage: Int,
        name: String
    ) : ShadowMap<CubeMapTarget>(width, width, translucentWidth, translucentWidth, usage or GpuTexture.USAGE_CUBEMAP_COMPATIBLE, name) {
        override fun create(name: String, width: Int, height: Int, usage: Int, color: Boolean): CubeMapTarget {
            return CubeMapTarget(
                name,
                width,
                color,
                true,
                GpuFormat.RGBA8_UNORM,
                usage
            )
        }
    }

    class Flat(
        width: Int,
        height: Int,
        translucentWidth: Int,
        translucentHeight: Int,
        usage: Int,
        name: String
    ) : ShadowMap<VibrancyTextureTarget>(width, height, translucentWidth, translucentHeight, usage, name) {
        override fun create(name: String, width: Int, height: Int, usage: Int, color: Boolean): VibrancyTextureTarget {
            return VibrancyTextureTarget(
                name,
                width,
                height,
                color,
                true,
                GpuFormat.RGBA8_UNORM,
                usage
            )
        }
    }

    companion object {
        var count = 0
            private set
        var translucentCount = 0
            private set

        @JvmField
        val empty = CubeMapTarget(
            "Empty point light shadow map",
            1,
            true,
            true,
            GpuFormat.RGBA8_UNORM,
            GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING or GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_CUBEMAP_COMPATIBLE
        )

        init {
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                empty.colorTexture!!,
                Vector4f(1f, 1f, 1f, 0f), // set to (1, 1, 1, 0) for translucent textures, since the equation is mix(light.rgb * shadow.rgb, light.rgb, shadow.a)
                empty.depthTexture!!,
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
            translucentCount--
            it.destroyBuffers()
        }
    }
}