package net.typho.vibrancy

import com.mojang.blaze3d.PrimitiveTopology
import com.mojang.blaze3d.pipeline.*
import com.mojang.blaze3d.platform.BlendFactor
import com.mojang.blaze3d.platform.CompareOp
import com.mojang.blaze3d.shaders.UniformType
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.rendertype.OutputTarget
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.resources.Identifier
import net.typho.vibrancy.ext.RenderPipelineExt

object VibrancyRenderPipelines {
    @JvmStatic
    fun RenderPipeline.Builder.withDefaultDefines(): RenderPipeline.Builder {
        if (RenderSystem.getDevice().deviceInfo.isZZeroToOne) {
            withShaderDefine("ZERO_TO_ONE")
        }

        return withShaderDefine("USE_VERTEX_COMPRESSION")
    }

    @JvmStatic
    fun RenderPipeline.Builder.withGeometryShader(id: Identifier): RenderPipeline.Builder {
        (this as RenderPipelineExt.Builder).`vibrancy$withGeometryShader`(id)
        return this
    }

    @JvmField
    val raytracedLightShadowMap = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(Vibrancy.id("raytraced_light/shadow_map"))
            .withVertexShader(Vibrancy.id("raytraced_light/shadow_map"))
            .withGeometryShader(Vibrancy.id("raytraced_light/shadow_map"))
            .withFragmentShader(Vibrancy.id("raytraced_light/shadow_map"))
            .withDefaultDefines()
            .withBindGroupLayout(
                BindGroupLayout.builder()
                .withSampler("u_BlockTex")
                .withUniform("u_Globals", UniformType.UNIFORM_BUFFER)
                .withUniform("u_LightInfo", UniformType.UNIFORM_BUFFER)
                .build())
            .withCull(true)
            .withDepthStencilState(DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withVertexBinding(0, CompactChunkVertex.VERTEX_FORMAT)
            .build()
    )
    @JvmField
    val raytracedLightDynamicShadowMap = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(Vibrancy.id("raytraced_light/shadow_map_dynamic"))
            .withVertexShader(Vibrancy.id("raytraced_light/shadow_map_dynamic"))
            .withGeometryShader(Vibrancy.id("raytraced_light/shadow_map"))
            .withFragmentShader(Vibrancy.id("raytraced_light/shadow_map"))
            .withDefaultDefines()
            .withBindGroupLayout(BindGroupLayout.builder()
                .withSampler("u_BlockTex")
                .withUniform("u_LightInfo", UniformType.UNIFORM_BUFFER)
                .build())
            .withCull(true)
            .withDepthStencilState(DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL)
            .build()
    )
    @JvmField
    val raytracedLight = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(Vibrancy.id("raytraced_light/render"))
            .withVertexShader(Vibrancy.id("raytraced_light/render"))
            .withFragmentShader(Vibrancy.id("raytraced_light/render"))
            .withDefaultDefines()
            .withBindGroupLayout(BindGroupLayout.builder()
                .withSampler("u_BlockTex")
                .withSampler("u_MaterialTex")
                .withSampler("u_ShadowTex")
                .withSampler("u_TranslucentColorTex")
                .withSampler("u_TranslucentDepthTex")
                .withSampler("u_DynamicShadowTex")
                .withUniform("u_Globals", UniformType.UNIFORM_BUFFER)
                .withUniform("u_LightInfo", UniformType.UNIFORM_BUFFER)
                .build())
            .withCull(true)
            .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, 1f, 4f))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withVertexBinding(0, CompactChunkVertex.VERTEX_FORMAT)
            .withColorTargetState(ColorTargetState(BlendFunction(BlendFactor.ONE, BlendFactor.ONE)))
            .build()
    )
    @JvmField
    val raytracedLightDynamic = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(Vibrancy.id("raytraced_light/render_dynamic"))
            .withVertexShader(Vibrancy.id("raytraced_light/render_dynamic"))
            .withFragmentShader(Vibrancy.id("raytraced_light/render"))
            .withDefaultDefines()
            .withBindGroupLayout(BindGroupLayout.builder()
                .withSampler("u_BlockTex")
                .withSampler("u_MaterialTex")
                .withSampler("u_ShadowTex")
                .withSampler("u_TranslucentColorTex")
                .withSampler("u_TranslucentDepthTex")
                .withSampler("u_DynamicShadowTex")
                .withUniform("u_Globals", UniformType.UNIFORM_BUFFER)
                .withUniform("u_LightInfo", UniformType.UNIFORM_BUFFER)
                .build())
            .withCull(true)
            .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, 1f, 4f))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL)
            .withColorTargetState(ColorTargetState(BlendFunction(BlendFactor.ONE, BlendFactor.ONE)))
            .build()
    )

    @JvmField
    val subtleLight = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(Vibrancy.id("subtle_light/render"))
            .withVertexShader(Vibrancy.id("subtle_light/render"))
            .withFragmentShader(Vibrancy.id("subtle_light/render"))
            .withDefaultDefines()
            .withBindGroupLayout(BindGroupLayout.builder()
                .withSampler("u_BlockTex")
                .withSampler("u_LightTex")
                .withUniform("u_Globals", UniformType.UNIFORM_BUFFER)
                .build())
            .withCull(true)
            .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, 1f, 4f))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withVertexBinding(0, CompactChunkVertex.VERTEX_FORMAT)
            .withColorTargetState(ColorTargetState(BlendFunction(BlendFactor.ONE, BlendFactor.ONE)))
            .build()
    )

    @JvmField
    val skyLightShadowMap = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(Vibrancy.id("sky_light/shadow_map"))
            .withVertexShader(Vibrancy.id("sky_light/shadow_map"))
            .withFragmentShader(Vibrancy.id("sky_light/shadow_map"))
            .withDefaultDefines()
            .withBindGroupLayout(BindGroupLayout.builder()
                .withSampler("u_BlockTex")
                .withUniform("u_Globals", UniformType.UNIFORM_BUFFER)
                .build())
            .withCull(false) // incomplete chunks at edge of render distance
            .withDepthStencilState(DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withVertexBinding(0, CompactChunkVertex.VERTEX_FORMAT)
            .withColorTargetState(ColorTargetState(BlendFunction(BlendFactor.ONE, BlendFactor.ONE)))
            .build()
    )
    @JvmField
    val skyLight = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(Vibrancy.id("sky_light/render"))
            .withVertexShader(Vibrancy.id("sky_light/render"))
            .withFragmentShader(Vibrancy.id("sky_light/render"))
            .withDefaultDefines()
            .withBindGroupLayout(BindGroupLayout.builder()
                .withSampler("u_BlockTex")
                .withSampler("u_ShadowTex")
                .withSampler("u_TranslucentColorTex")
                .withSampler("u_TranslucentDepthTex")
                .withUniform("u_Globals", UniformType.UNIFORM_BUFFER)
                .build())
            .withCull(true)
            .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, -1f, -1f))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withVertexBinding(0, CompactChunkVertex.VERTEX_FORMAT)
            .withColorTargetState(ColorTargetState(BlendFunction(BlendFactor.ONE, BlendFactor.ONE)))
            .build()
    )
    @JvmField
    val debugLines = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
            .withLocation(Vibrancy.id("debug_lines"))
            .withDepthStencilState(DepthStencilState(CompareOp.ALWAYS_PASS, false))
            .build()
    )
    @JvmField
    val debugLinesRenderType = RenderType.create(
        Vibrancy.id("debug_lines").toString(),
        RenderSetup.builder(debugLines)
            .setOutputTarget(OutputTarget.ITEM_ENTITY_TARGET)
            .createRenderSetup()
    )
    @JvmField
    val pushConstantSizes = mapOf(
        raytracedLight to 44,
        raytracedLightDynamic to 12,
        raytracedLightShadowMap to 12,
        raytracedLightDynamicShadowMap to 12,
        skyLight to 128,
        skyLightShadowMap to 80,
        subtleLight to 12
    )

    @JvmStatic
    fun initialize() = Unit
}