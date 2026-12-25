package net.typho.vibrancy

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.GpuTexture
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.caffeinemc.mods.sodium.client.render.viewport.ViewportProvider
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.fabricmc.fabric.api.resource.v1.ResourceLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.debug.DebugScreenEntries
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.client.renderer.texture.SpriteContents
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.resources.metadata.animation.FrameSize
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.PackType
import net.minecraft.world.level.CardinalLighting
import net.typho.vibrancy.debug.VibrancyDebugInfo
import net.typho.vibrancy.ext.RenderRegionExt
import net.typho.vibrancy.ext.SpriteContentsExt
import net.typho.vibrancy.mixin.atlas.AnimatedTextureAccessor
import net.typho.vibrancy.mixin.atlas.SpriteContentsAccessor
import net.typho.vibrancy.mixin.collection.DefaultChunkRendererAccessor
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.mixin.render.RenderSectionManagerAccessor
import net.typho.vibrancy.mixin.render.TextureManagerAccessor
import net.typho.vibrancy.storage.EntityBuffer
import net.typho.vibrancy.storage.RaytracedLight
import net.typho.vibrancy.util.ShadowMap
import org.lwjgl.system.MemoryUtil.memGetInt
import org.lwjgl.system.MemoryUtil.memPutInt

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

    val drawContext by lazy { DrawContext.create() }

    @JvmField
    val endCardinalLighting = CardinalLighting(0.5f, 1f, 0.8f, 0.8f, 0.6f, 0.6f)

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
    val entityIdRenderStateKey = RenderStateDataKey.create<Int> { "vibrancy:entity_id" }

    @JvmField
    val solidPasses = listOf(DefaultTerrainRenderPasses.SOLID, DefaultTerrainRenderPasses.CUTOUT)
    @JvmField
    val translucentPasses = listOf(DefaultTerrainRenderPasses.TRANSLUCENT)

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
        if (!section.isInvisible) {
            onSectionChanged(section)
        }
    }

    @JvmStatic
    fun onSectionChanged(section: RenderSection) {
        sectionsChangedThisFrame++
        allBlockLightStorages().forEach { it.onSectionChanged(section) }
    }

    @JvmStatic
    fun addDrawCommands(batch: MultiDrawBatch, pMeshData: Long, mask: Int) {
        // we don't care about translucency sorting, so use this cursed technique (a lot of those in this mod) to force shared index
        val baseElement = memGetInt(pMeshData)
        memPutInt(pMeshData, 0)
        DefaultChunkRendererAccessor.`vibrancy$addSharedIndexedDrawCommands`(batch, pMeshData, mask)
        memPutInt(pMeshData, baseElement)
    }

    override fun onInitializeClient() {
        LevelRenderEvents.START_MAIN.register {
            sectionsChangedThisFrame = 0
            drawCallsThisFrame = 0
            EntityBuffer.clear()
        }
        LevelExtractionEvents.END_EXTRACTION.register {
            val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()
            allBlockLightStorages().forEach { it.collectDynamic(viewport) }
            SkyLight.collectDynamic(viewport)
        }
        LevelRenderEvents.END_MAIN.register {
            VibrancyDebugInfo.selectedLight = null
        }
        LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register {
            val cameraPos = Minecraft.getInstance().gameRenderer.mainCamera().position()
            val camera = CameraTransform(cameraPos.x, cameraPos.y, cameraPos.z)
            val target = Minecraft.getInstance().gameRenderer.mainRenderTarget()
            val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()

            allBlockLightStorages().forEach { it.render(camera, target, viewport, drawContext, false) }
            SkyLight.preRender(camera, drawContext)
            SkyLight.render(camera, target, drawContext, false)
        }
        LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register {
            val cameraPos = Minecraft.getInstance().gameRenderer.mainCamera().position()
            val camera = CameraTransform(cameraPos.x, cameraPos.y, cameraPos.z)
            val target = Minecraft.getInstance().gameRenderer.mainRenderTarget()
            val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()

            allBlockLightStorages().forEach { it.render(camera, target, viewport, drawContext, true) }
            SkyLight.render(camera, target, drawContext, true)
        }
        LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES.register {
            val cameraPos = Minecraft.getInstance().gameRenderer.mainCamera().position()
            val camera = CameraTransform(cameraPos.x, cameraPos.y, cameraPos.z)
            val target = Minecraft.getInstance().gameRenderer.mainRenderTarget()
            val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()

            allBlockLightStorages().forEach { it.renderDynamic(camera, target, viewport, drawContext) }
        }
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(id("block_lights"), BlockLightInfoLoader)
        ClientLifecycleEvents.CLIENT_STOPPING.register {
            EntityBuffer.close()
            SkyLight.close()
            ShadowMap.empty.destroyBuffers()
        }
    }
}