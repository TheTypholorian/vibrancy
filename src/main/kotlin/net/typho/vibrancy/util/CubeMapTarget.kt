package net.typho.vibrancy.util

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.GpuTextureView
import com.mojang.blaze3d.vulkan.VulkanGpuTextureView
import net.typho.vibrancy.ThreadLocals
import org.joml.Vector4f

open class CubeMapTarget(
    label: String?,
    width: Int,
    @JvmField
    val useColor: Boolean,
    useDepth: Boolean,
    colorFormat: GpuFormat,
    @JvmField
    val usage: Int
) : RenderTarget(label, useDepth, colorFormat) {
    var colorTextureRenderView: GpuTextureView? = null
        protected set
    var depthTextureRenderView: GpuTextureView? = null
        protected set

    init {
        resize(width, width)
    }

    override fun destroyBuffers() {
        if (colorTextureRenderView !== colorTextureView) {
            colorTextureRenderView?.close()
            colorTextureRenderView = null
        }

        if (depthTextureRenderView !== depthTextureView) {
            depthTextureRenderView?.close()
            depthTextureRenderView = null
        }

        super.destroyBuffers()
    }

    override fun createBuffers(width: Int, height: Int) {
        RenderSystem.assertOnRenderThread()
        val device = RenderSystem.getDevice()
        val maxTextureSize = device.deviceInfo.limits().maxTextureSize()

        if (width > 0 && width <= maxTextureSize && height > 0 && height <= maxTextureSize) {
            this.width = width
            this.height = height

            if (useDepth) {
                depthTexture = device.createTexture({ "$label / Depth" }, usage, GpuFormat.D32_FLOAT, width, height, 6, 1)
                depthTextureView = device.createTextureView(depthTexture!!)

                if (depthTextureView is VulkanGpuTextureView) {
                    ThreadLocals.vkCreating2DArrayTextureView.set(Unit)
                    depthTextureRenderView = device.createTextureView(depthTexture!!)
                    ThreadLocals.vkCreating2DArrayTextureView.remove()
                } else {
                    depthTextureRenderView = depthTextureView
                }

                RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(depthTexture!!, 1.0)
            }

            if (useColor) {
                colorTexture = device.createTexture({ "$label / Color" }, usage, format, width, height, 6, 1)
                colorTextureView = device.createTextureView(colorTexture!!)

                if (colorTextureView is VulkanGpuTextureView) {
                    ThreadLocals.vkCreating2DArrayTextureView.set(Unit)
                    colorTextureRenderView = device.createTextureView(colorTexture!!)
                    ThreadLocals.vkCreating2DArrayTextureView.remove()
                } else {
                    colorTextureRenderView = colorTextureView
                }

                RenderSystem.getDevice().createCommandEncoder().clearColorTexture(colorTexture!!, Vector4f(1f, 1f, 1f, 0f))
            }
        } else {
            throw IllegalArgumentException("Texture target ${width}x${height} size out of bounds (max. size: $maxTextureSize)")
        }
    }
}