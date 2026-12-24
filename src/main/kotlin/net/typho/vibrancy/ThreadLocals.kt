package net.typho.vibrancy

import com.mojang.blaze3d.opengl.GlShaderModule
import com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule

object ThreadLocals {
    @JvmField
    val glGeometryShader = ThreadLocal<GlShaderModule>()
    @JvmField
    val vkGeometryShaderModule = ThreadLocal<IntermediaryShaderModule>()
    @JvmField
    val vkGeometryShader = ThreadLocal<Long>()
    @JvmField
    val vkCreating2DArrayTextureView = ThreadLocal<Unit>()
}