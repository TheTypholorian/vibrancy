package net.typho.vibrancy.util

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import org.joml.Vector4f

open class VibrancyTextureTarget(
    label: String?,
    width: Int,
    height: Int,
    @JvmField
    val useColor: Boolean,
    useDepth: Boolean,
    colorFormat: GpuFormat,
    @JvmField
    val usage: Int
) : RenderTarget(label, useDepth, colorFormat) {
    init {
        resize(width, height)
    }

    override fun createBuffers(width: Int, height: Int) {
        RenderSystem.assertOnRenderThread()
        val device = RenderSystem.getDevice()
        val maxTextureSize = device.deviceInfo.limits().maxTextureSize()

        if (width > 0 && width <= maxTextureSize && height > 0 && height <= maxTextureSize) {
            this.width = width
            this.height = height

            if (useDepth) {
                depthTexture = device.createTexture({ "$label / Depth" }, usage, GpuFormat.D32_FLOAT, width, height, 1, 1)
                depthTextureView = device.createTextureView(depthTexture!!)
                RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(depthTexture!!, 1.0)
            }

            if (useColor) {
                colorTexture = device.createTexture({ "$label / Color" }, usage, format, width, height, 1, 1)
                colorTextureView = device.createTextureView(colorTexture!!)
                RenderSystem.getDevice().createCommandEncoder().clearColorTexture(colorTexture!!, Vector4f(1f, 1f, 1f, 0f))
            }
        } else {
            throw IllegalArgumentException("Texture target ${width}x${height} size out of bounds (max. size: $maxTextureSize)")
        }
    }
}