package net.typho.vibrancy

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.PrimitiveTopology
import com.mojang.blaze3d.pipeline.*
import com.mojang.blaze3d.platform.BlendFactor
import com.mojang.blaze3d.platform.CompareOp
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.shaders.UniformType
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.GpuTexture
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.caffeinemc.mods.sodium.client.render.viewport.ViewportProvider
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.fabricmc.fabric.api.resource.v1.ResourceLoader
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.debug.DebugScreenEntries
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.rendertype.OutputTarget
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.client.renderer.texture.SpriteContents
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.resources.metadata.animation.FrameSize
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.PackType
import net.typho.vibrancy.debug.VibrancyDebugInfo
import net.typho.vibrancy.ext.RenderPipelineExt
import net.typho.vibrancy.ext.RenderRegionExt
import net.typho.vibrancy.ext.SpriteContentsExt
import net.typho.vibrancy.mixin.atlas.AnimatedTextureAccessor
import net.typho.vibrancy.mixin.atlas.SpriteContentsAccessor
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.mixin.render.RenderSectionManagerAccessor
import net.typho.vibrancy.mixin.render.TextureManagerAccessor
import net.typho.vibrancy.storage.EntityShadowBuffer
import net.typho.vibrancy.storage.RaytracedLight
import java.awt.Rectangle

object Vibrancy : ClientModInitializer {
    const val MOD_ID = "vibrancy"

    @JvmStatic
    fun id(path: String) = Identifier.fromNamespaceAndPath(MOD_ID, path)

    @JvmField
    val transmissionAtlasLocation = id("textures/atlas/blocks/transmission.png")
    @JvmField
    val transmissionAtlasId = id("blocks/transmission")
    @JvmField
    val materialAtlasLocation = id("textures/atlas/blocks/material.png")
    @JvmField
    val materialAtlasId = id("blocks/material")

    @JvmField
    val currentViewport = ThreadLocal<Rectangle>()

    val drawContext by lazy { DrawContext.create() }

    @JvmField
    val raytracedLightShadowMapPipeline = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(id("raytraced_light/shadow_map"))
            .withVertexShader(id("raytraced_light/shadow_map"))
            .apply { (this as RenderPipelineExt.Builder).`vibrancy$withGeometryShader`(id("raytraced_light/shadow_map")) }
            .withFragmentShader(id("raytraced_light/shadow_map"))
            .withShaderDefine("USE_VERTEX_COMPRESSION")
            .withBindGroupLayout(BindGroupLayout.builder()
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
    val raytracedLightDynamicShadowMapPipeline = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(id("raytraced_light/shadow_map_dynamic"))
            .withVertexShader(id("raytraced_light/shadow_map_dynamic"))
            .apply { (this as RenderPipelineExt.Builder).`vibrancy$withGeometryShader`(id("raytraced_light/shadow_map")) }
            .withFragmentShader(id("raytraced_light/shadow_map"))
            .withShaderDefine("USE_VERTEX_COMPRESSION")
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
    val raytracedLightRenderPipeline = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(id("raytraced_light/render"))
            .withVertexShader(id("raytraced_light/render"))
            .withFragmentShader(id("raytraced_light/render"))
            .withShaderDefine("USE_VERTEX_COMPRESSION")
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
    val raytracedLightDynamicRenderPipeline = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(id("raytraced_light/render_dynamic"))
            .withVertexShader(id("raytraced_light/render_dynamic"))
            .withFragmentShader(id("raytraced_light/render"))
            .withShaderDefine("USE_VERTEX_COMPRESSION")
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
    val subtleLightRenderPipeline = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(id("subtle_light/render"))
            .withVertexShader(id("subtle_light/render"))
            .withFragmentShader(id("subtle_light/render"))
            .withShaderDefine("USE_VERTEX_COMPRESSION")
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
    val skyLightShadowMapPipeline = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(id("sky_light/shadow_map"))
            .withVertexShader(id("sky_light/shadow_map"))
            .withFragmentShader(id("sky_light/shadow_map"))
            .withShaderDefine("USE_VERTEX_COMPRESSION")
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
    val skyLightRenderPipeline = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(id("sky_light/render"))
            .withVertexShader(id("sky_light/render"))
            .withFragmentShader(id("sky_light/render"))
            .withShaderDefine("USE_VERTEX_COMPRESSION")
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
    val debugLinesRenderPipeline = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
            .withLocation(id("debug_lines"))
            .withDepthStencilState(DepthStencilState(CompareOp.ALWAYS_PASS, false))
            .build()
    )
    @JvmField
    val debugLinesRenderType = RenderType.create(
        id("debug_lines").toString(),
        RenderSetup.builder(debugLinesRenderPipeline)
			.setOutputTarget(OutputTarget.ITEM_ENTITY_TARGET)
            .createRenderSetup()
    )
    @JvmField
    val pushConstantSizes = mapOf(
        raytracedLightRenderPipeline to 44,
        raytracedLightDynamicRenderPipeline to 12,
        raytracedLightShadowMapPipeline to 16,
        raytracedLightDynamicShadowMapPipeline to 16,
        skyLightRenderPipeline to 128,
        skyLightShadowMapPipeline to 80,
        subtleLightRenderPipeline to 12
    )

    val emptyTexture by lazy {
        RenderSystem.getDevice().createTextureView(RenderSystem.getDevice().createTexture(
            "Empty texture",
            GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM,
            1,
            1,
            1,
            1
        ).also { texture ->
            NativeImage(1, 1, true).use {
                RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, it)
            }
        })
    }
    @JvmField
    val debugReloadSelectedLight = KeyMappingHelper.registerKeyMapping(KeyMapping(
        "key.vibrancy.debug.reload_selected_light",
        InputConstants.KEY_F8,
        KeyMapping.Category.DEBUG
    ))

    @JvmField
    val entityIdRenderStateKey = RenderStateDataKey.create<Int> { "vibrancy:entity_id" }

    @JvmField
    val solidPasses = listOf(DefaultTerrainRenderPasses.SOLID, DefaultTerrainRenderPasses.CUTOUT)

    @JvmField
    var sectionsChangedThisFrame = 0
    @JvmField
    var drawCallsThisFrame = 0

    @JvmField
    val debugInfo = DebugScreenEntries.register(id("info"), VibrancyDebugInfo)

    @JvmStatic
    fun RenderSection.isVisible(viewport: Viewport?): Boolean {
        val tree = ((SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`() as RenderSectionManagerAccessor).`vibrancy$renderTree`() ?: return false
        return !isInvisible && (viewport?.isBoxVisible(centerX, centerY, centerZ) ?: true) && tree.tree.isSectionPresent(chunkX, chunkY, chunkZ)
    }

    @JvmStatic
    fun SpriteContents.copyWithName(name: Identifier): SpriteContents {
        this as SpriteContentsAccessor

        return SpriteContents(
            name,
            FrameSize(width(), height()),
            `vibrancy$originalImage`()
        ).also {
            it as SpriteContentsExt

            `vibrancy$animatedTexture`()?.let { animation ->
                animation as AnimatedTextureAccessor
                it.`vibrancy$animatedTexture`(AnimatedTextureAccessor.`vibrancy$init`(
                    it,
                    animation.frames,
                    animation.`vibrancy$frameRowSize`(),
                    animation.`vibrancy$interpolateFrames`()
                ))
            }
        }
    }

    @JvmStatic
    fun getMissingSpriteForOverlay(overlayType: String, mainSprite: TextureAtlasSprite, name: Identifier): SpriteContents {
        return when (overlayType) {
            "transmission" -> mainSprite.contents().copyWithName(name)
            "material" -> SpriteContents(
                name,
                FrameSize(mainSprite.contents().width(), mainSprite.contents().height()),
                NativeImage(mainSprite.contents().width(), mainSprite.contents().height(), true)
            )
            else -> throw IllegalArgumentException(overlayType)
        }
    }

    @JvmStatic
    fun getOverlayTexture(texture: Identifier, type: String, fallbackToRegular: Boolean): AbstractTexture? {
        val lookup = (Minecraft.getInstance().textureManager as TextureManagerAccessor).`vibrancy$byPath`()
        val atlas = Minecraft.getInstance().atlasManager.atlasByTexture[texture]

        if (atlas != null) {
            val id = id("textures/atlas/${atlas.config.definitionLocation.toShortString().replace(':', '/')}.png")

            lookup[id]?.let { return it }

            if (fallbackToRegular) {
                return atlas.atlas
            }

            return null
        }

        val id = if (texture.path.startsWith("textures/")) texture.withPath { "textures/rtx/$type/" + texture.path.removePrefix("textures/") } else texture.withPrefix("rtx/$type/")

        lookup[id]?.let { return it }

        if (fallbackToRegular) {
            lookup[texture]?.let { return it }
        }

        return null
    }

    @JvmStatic
    fun getBlockLightAt(pos: BlockPos): RaytracedLight? {
        val sectionManager = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`() ?: return null
        val storage = ((sectionManager.regions.getForChunk(pos.x shr 4, pos.y shr 4, pos.z shr 4) ?: return null) as RenderRegionExt).`vibrancy$getBlockLightStorage`() ?: return null
        return storage.raytracedLights[pos]
    }

    @JvmStatic
    fun allBlockLightStorages() = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`()?.regions?.loadedRegions?.mapNotNull { (it as RenderRegionExt).`vibrancy$getBlockLightStorage`() } ?: listOf()

    @JvmStatic
    fun onSectionAdded(section: RenderSection) {
        sectionsChangedThisFrame++
        allBlockLightStorages().forEach { it.onSectionChanged(section) }
    }

    @JvmStatic
    fun onSectionChanged(section: RenderSection) {
        sectionsChangedThisFrame++
        allBlockLightStorages().forEach { it.onSectionChanged(section) }
    }

    override fun onInitializeClient() {
        LevelRenderEvents.START_MAIN.register {
            sectionsChangedThisFrame = 0
            drawCallsThisFrame = 0
        }
        LevelRenderEvents.END_EXTRACTION.register {
            EntityShadowBuffer.clear()
            val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()
            allBlockLightStorages().forEach { it.collectDynamic(viewport) }
        }
        LevelRenderEvents.END_MAIN.register {
            VibrancyDebugInfo.selectedLight = null
        }
        LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register {
            val cameraPos = Minecraft.getInstance().gameRenderer.mainCamera().position()
            val camera = CameraTransform(cameraPos.x, cameraPos.y, cameraPos.z)
            val target = Minecraft.getInstance().gameRenderer.mainRenderTarget()
            val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()

            allBlockLightStorages().forEach { it.render(camera, target, viewport, drawContext) }
            //SkyLight.render(camera, target)
        }
        // AFTER_TRANSLUCENT_FEATURES runs before said features are actually rendered so we inject here
        LevelRenderEvents.BEFORE_GIZMOS.register {
            val cameraPos = Minecraft.getInstance().gameRenderer.mainCamera().position()
            val camera = CameraTransform(cameraPos.x, cameraPos.y, cameraPos.z)
            val target = Minecraft.getInstance().gameRenderer.mainRenderTarget()
            //allBlockLightStorages().forEach { it.renderDynamic(camera, target, drawContext) }
        }
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(id("block_lights"), BlockLightInfoLoader)
    }
}