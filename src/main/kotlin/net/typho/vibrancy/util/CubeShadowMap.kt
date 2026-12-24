package net.typho.vibrancy.util

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.GpuSampler
import com.mojang.blaze3d.textures.GpuTexture
import net.typho.vibrancy.storage.RaytracedLight
import org.joml.Vector4f

class CubeShadowMap(
    @JvmField
    val width: Int,
    @JvmField
    val usage: Int,
    @JvmField
    val name: String
) : AutoCloseable {
    @JvmField
    val solid = CubeMapTarget(
        "$name (solid)",
        width,
        true,
        GpuFormat.RGBA8_UNORM,
        usage
    )
    var translucent: CubeMapTarget? = null
        set(value) {
            field?.destroyBuffers()
            field = value
        }

    fun translucentOrNew() = translucent ?: CubeMapTarget(
        "$name (translucent)",
        width,
        true,
        GpuFormat.RGBA8_UNORM,
        usage
    ).also {
        translucentCount++
        translucent = it
    }

    fun bind(pass: RenderPass, name: String, sampler: GpuSampler) {
        pass.bindTexture(name, solid.depthTextureView!!, sampler)
        val translucent = translucent ?: empty
        pass.bindTexture("${name}TranslucentColor", translucent.colorTextureView!!, sampler)
        pass.bindTexture("${name}TranslucentDepth", translucent.depthTextureView!!, sampler)
    }

    companion object {
        var count = 0
            private set
        var translucentCount = 0
            private set

        @JvmField
        val empty = CubeMapTarget(
            "Empty point light shadow map",
            RaytracedLight.TEXTURE_SIZE,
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