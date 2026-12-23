package net.typho.vibrancy.util

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem

open class VibrancyTextureTarget(
    label: String?,
    width: Int,
    height: Int,
    useDepth: Boolean,
    colorFormat: GpuFormat,
    @JvmField
    val depthFormat: GpuFormat,
    @JvmField
    val usage: Int
) : TextureTarget(label, width, height, useDepth, colorFormat) {
    override fun createBuffers(width: Int, height: Int) {
        RenderSystem.assertOnRenderThread()
        val device = RenderSystem.getDevice()
        val maxTextureSize = device.deviceInfo.limits().maxTextureSize()

        if (width > 0 && width <= maxTextureSize && height > 0 && height <= maxTextureSize) {
            this.width = width
            this.height = height

            if (useDepth) {
                depthTexture = device.createTexture({ "$label / Depth" }, usage, depthFormat, width, height, 1, 1)
                depthTextureView = device.createTextureView(depthTexture!!)
            }

            colorTexture = device.createTexture({ "$label / Color" }, usage, format, width, height, 1, 1)
            colorTextureView = device.createTextureView(colorTexture!!)
        } else {
            throw IllegalArgumentException("Texture target ${width}x${height} size out of bounds (max. size: $maxTextureSize)")
        }
    }
}