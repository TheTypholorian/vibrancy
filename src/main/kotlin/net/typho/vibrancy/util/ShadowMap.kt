package net.typho.vibrancy.util

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.GpuTexture
import com.mojang.blaze3d.textures.GpuTextureView
import com.mojang.blaze3d.textures.TextureFormat

class ShadowMap(
    @JvmField
    val width: Int,
    @JvmField
    val height: Int,
    @JvmField
    val name: String
) : AutoCloseable {
    @JvmField
    val solidDepth = RenderSystem.getDevice().createTexture(
        { "$name (solid)" },
        GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING,
        TextureFormat.DEPTH32,
        width,
        height,
        1,
        1
    )
    @JvmField
    val solidDepthView = RenderSystem.getDevice().createTextureView(solidDepth)
    var translucentTexture: TranslucentTexture? = null
        set(value) {
            field?.close()
            field = value
        }

    fun translucentLayerOrNew() = translucentTexture ?: TranslucentTexture().also { translucentTexture = it }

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
        solidDepthView.close()
        solidDepth.close()
        translucentTexture?.close()
    }

    inner class TranslucentTexture(
        @JvmField
        val color: GpuTexture = RenderSystem.getDevice().createTexture(
            { "$name (translucent color)" },
            GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING,
            TextureFormat.RGBA8,
            width, // TODO do these need to be full size?
            height,
            1,
            1
        ),
        @JvmField
        val depth: GpuTexture = RenderSystem.getDevice().createTexture(
            { "$name (translucent depth)" },
            GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING,
            TextureFormat.DEPTH32,
            width,
            height,
            1,
            1
        ),
        @JvmField
        val colorView: GpuTextureView = RenderSystem.getDevice().createTextureView(color),
        @JvmField
        val depthView: GpuTextureView = RenderSystem.getDevice().createTextureView(depth)
    ) : AutoCloseable {
        init {
            translucentCount++
        }

        override fun close() {
            translucentCount--
            colorView.close()
            depthView.close()
            color.close()
            depth.close()
        }
    }
}