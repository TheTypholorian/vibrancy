package net.typho.vibrancy

import com.mojang.blaze3d.opengl.GlShaderModule
import com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule
import java.awt.Rectangle

object ThreadLocals {
    @JvmField
    val currentViewport = ThreadLocal<Rectangle>()
    @JvmField
    val glGeometryShader = ThreadLocal<GlShaderModule>()
    @JvmField
    val vkGeometryShaderModule = ThreadLocal<IntermediaryShaderModule>()
    @JvmField
    val vkGeometryShader = ThreadLocal<Long>()
}