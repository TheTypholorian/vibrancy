package net.typho.vibrancy.util

import com.mojang.blaze3d.GpuFormat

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
    val name: String,
    @JvmField
    val layers: Int
) : AutoCloseable {
    @JvmField
    val solid = VibrancyTextureTarget(
        "$name (solid)",
        width,
        height,
        true,
        GpuFormat.RGBA8_UNORM,
        depthFormat,
        usage,
        layers
    )
    var translucent: VibrancyTextureTarget? = null
        set(value) {
            field?.destroyBuffers()
            field = value
        }

    fun translucentOrNew() = translucent ?: VibrancyTextureTarget(
        "$name (translucent)",
        width,
        height,
        true,
        GpuFormat.RGBA8_UNORM,
        depthFormat,
        usage,
        layers
    ).also {
        translucentCount++
        translucent = it
    }

    companion object {
        var count = 0
            private set
        var translucentCount = 0
            private set

        /*
        @JvmField
        val emptyPointLightMap = VibrancyTextureTarget(
            "Empty point light shadow map",
            RaytracedLight.TEXTURE_SIZE,
            RaytracedLight.TEXTURE_SIZE,
            true,
            GpuFormat.RGBA8_UNORM,
            GpuFormat.D32_FLOAT,
            GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING or GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_CUBEMAP_COMPATIBLE,
            6
        )

        init {
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                emptyPointLightMap.colorTexture!!,
                Vector4f(1f, 1f, 1f, 0f), // set to (1, 1, 1, 0) for translucent textures, since the equation is mix(light.rgb * shadow.rgb, light.rgb, shadow.a)
                emptyPointLightMap.depthTexture!!,
                1.0
            )
        }
         */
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