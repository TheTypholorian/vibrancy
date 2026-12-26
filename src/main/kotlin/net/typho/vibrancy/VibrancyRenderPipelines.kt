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

    @JvmStatic
    fun RenderPipeline.Builder.withDepthOnly(): RenderPipeline.Builder {
        (this as RenderPipelineExt.Builder).`vibrancy$withDepthOnly`()
        withShaderDefine("DEPTH_ONLY")
        return this
    }

    @JvmField
    val raytracedLightShadowMapSnippet = RenderPipeline.builder()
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
        .buildSnippet()

    @JvmField
    val raytracedLightShadowMap = RenderPipelines.register(
        RenderPipeline.builder(raytracedLightShadowMapSnippet)
            .withLocation(Vibrancy.id("raytraced_light/shadow_map"))
            .withVertexShader(Vibrancy.id("raytraced_light/shadow_map"))
            .withBindGroupLayout(BindGroupLayout.builder()
                .withUniform("u_Globals", UniformType.UNIFORM_BUFFER)
                .build())
            .withVertexBinding(0, CompactChunkVertex.VERTEX_FORMAT)
            .withDepthOnly()
            .build()
    )
    @JvmField
    val raytracedLightTranslucentShadowMap = RenderPipelines.register(
        RenderPipeline.builder(raytracedLightShadowMapSnippet)
            .withLocation(Vibrancy.id("raytraced_light/shadow_map_translucent"))
            .withVertexShader(Vibrancy.id("raytraced_light/shadow_map"))
            .withBindGroupLayout(BindGroupLayout.builder()
                .withUniform("u_Globals", UniformType.UNIFORM_BUFFER)
                .build())
            .withVertexBinding(0, CompactChunkVertex.VERTEX_FORMAT)
            .build()
    )
    @JvmField
    val raytracedLightDynamicShadowMap = RenderPipelines.register(
        RenderPipeline.builder(raytracedLightShadowMapSnippet)
            .withLocation(Vibrancy.id("raytraced_light/shadow_map_dynamic"))
            .withVertexShader(Vibrancy.id("raytraced_light/shadow_map_dynamic"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL)
            .withDepthOnly()
            .build()
    )

    @JvmField
    val raytracedLightSnippet = RenderPipeline.builder()
        .withFragmentShader(Vibrancy.id("raytraced_light/render"))
        .withDefaultDefines()
        .withBindGroupLayout(BindGroupLayout.builder()
            .withSampler("u_BlockTex")
            .withSampler("u_MaterialTex")
            .withSampler("u_ShadowMap")
            .withSampler("u_ShadowMapTranslucentColor")
            .withSampler("u_ShadowMapTranslucentDepth")
            .withSampler("u_DynamicShadowMap")
            .withUniform("u_Globals", UniformType.UNIFORM_BUFFER)
            .withUniform("u_LightInfo", UniformType.UNIFORM_BUFFER)
            .build())
        .withCull(true)
        .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, 1f, 4f))
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .withColorTargetState(ColorTargetState(BlendFunction(BlendFactor.ONE, BlendFactor.ONE)))
        .buildSnippet()
    @JvmField
    val raytracedLight = RenderPipelines.register(
        RenderPipeline.builder(raytracedLightSnippet)
            .withLocation(Vibrancy.id("raytraced_light/render"))
            .withVertexShader(Vibrancy.id("raytraced_light/render"))
            .withShaderDefine("DYNAMIC")
            .withVertexBinding(0, CompactChunkVertex.VERTEX_FORMAT)
            .build()
    )
    @JvmField
    val raytracedLightNoDynamic = RenderPipelines.register(
        RenderPipeline.builder(raytracedLightSnippet)
            .withLocation(Vibrancy.id("raytraced_light/render_no_dynamic"))
            .withVertexShader(Vibrancy.id("raytraced_light/render"))
            .withVertexBinding(0, CompactChunkVertex.VERTEX_FORMAT)
            .build()
    )
    @JvmField
    val raytracedLightDynamic = RenderPipelines.register(
        RenderPipeline.builder(raytracedLightSnippet)
            .withLocation(Vibrancy.id("raytraced_light/render_dynamic"))
            .withVertexShader(Vibrancy.id("raytraced_light/render_dynamic"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL)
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
    val skyLightShadowMapSnippet = RenderPipeline.builder()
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
        .buildSnippet()
    @JvmField
    val skyLightShadowMap = RenderPipelines.register(
        RenderPipeline.builder(skyLightShadowMapSnippet)
            .withLocation(Vibrancy.id("sky_light/shadow_map"))
            .withDepthOnly()
            .build()
    )
    @JvmField
    val skyLightCutoutShadowMap = RenderPipelines.register(
        RenderPipeline.builder(skyLightShadowMapSnippet)
            .withLocation(Vibrancy.id("sky_light/shadow_map_cutout"))
            .withShaderDefine("ALPHA_DISCARD")
            .withDepthOnly()
            .build()
    )
    @JvmField
    val skyLightTranslucentShadowMap = RenderPipelines.register(
        RenderPipeline.builder(skyLightShadowMapSnippet)
            .withLocation(Vibrancy.id("sky_light/shadow_map_translucent"))
            .withShaderDefine("ALPHA_DISCARD")
            .build()
    )
    @JvmField
    val skyLightDynamicShadowMap = RenderPipelines.register(
        RenderPipeline.builder(skyLightShadowMapSnippet)
            .withLocation(Vibrancy.id("sky_light/shadow_map_dynamic"))
            .withVertexShader(Vibrancy.id("sky_light/shadow_map_dynamic"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL)
            .withShaderDefine("ALPHA_DISCARD")
            .withDepthOnly()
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
                .withSampler("u_MaterialTex")
                .withSampler("u_ShadowMap")
                .withSampler("u_ShadowMapTranslucentColor")
                .withSampler("u_ShadowMapTranslucentDepth")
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
    val pushConstantSizes = mapOf(
        raytracedLight to 44,
        raytracedLightNoDynamic to 44,
        raytracedLightDynamic to 12,
        raytracedLightShadowMap to 12,
        raytracedLightTranslucentShadowMap to 12,
        raytracedLightDynamicShadowMap to 12,
        skyLight to 112,
        skyLightShadowMap to 80,
        skyLightCutoutShadowMap to 80,
        skyLightTranslucentShadowMap to 80,
        skyLightDynamicShadowMap to 80,
        subtleLight to 12
    )

    @JvmStatic
    fun initialize() = Unit
}