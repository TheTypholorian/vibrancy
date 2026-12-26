package net.typho.vibrancy

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.shaders.ShaderType
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.caffeinemc.mods.sodium.client.render.viewport.ViewportProvider
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.debug.DebugScreenEntries
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.client.renderer.texture.SpriteContents
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.resources.metadata.animation.FrameSize
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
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

//? if fabric {
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.fabricmc.fabric.api.resource.v1.ResourceLoader
import net.minecraft.server.packs.PackType
//? } elif neoforge {
/*import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent
import net.neoforged.neoforge.common.NeoForge
*///? }

//? if fabric {

object VibrancyInit : ClientModInitializer {
    override fun onInitializeClient() {
        Vibrancy.initialize()
        LevelRenderEvents.START_MAIN.register {
            Vibrancy.startMain()
        }
        LevelExtractionEvents.END_EXTRACTION.register {
            Vibrancy.endExtraction()
        }
        LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register {
            Vibrancy.afterOpaqueTerrain()
        }
        LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register {
            Vibrancy.afterTranslucentTerrain()
        }
        LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES.register {
            Vibrancy.afterTranslucentFeatures()
        }
        ClientLifecycleEvents.CLIENT_STOPPING.register {
            Vibrancy.clientStopping()
        }
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(Vibrancy.id("block_lights"), BlockLightInfoLoader)
    }
}
//? } elif neoforge {
/*@Mod(value = Vibrancy.MOD_ID, dist = [Dist.CLIENT])
class VibrancyInit(
    eventBus: IEventBus
) {
    init {
        Vibrancy.initialize()
        // startMain in mixin
        NeoForge.EVENT_BUS.addListener { event: ExtractLevelRenderStateEvent ->
            Vibrancy.endExtraction()
        }
        NeoForge.EVENT_BUS.addListener { event: RenderLevelStageEvent.AfterOpaqueBlocks ->
            Vibrancy.afterOpaqueTerrain()
        }
        NeoForge.EVENT_BUS.addListener { event: RenderLevelStageEvent.AfterTranslucentBlocks ->
            Vibrancy.afterTranslucentTerrain()
        }
        NeoForge.EVENT_BUS.addListener { event: RenderLevelStageEvent.AfterTranslucentFeatures ->
            Vibrancy.afterTranslucentFeatures()
        }
        NeoForge.EVENT_BUS.addListener { event: ClientStoppingEvent ->
            Vibrancy.clientStopping()
        }
        eventBus.addListener { event: AddClientReloadListenersEvent ->
            event.addListener(Vibrancy.id("block_lights"), BlockLightInfoLoader)
        }
    }
}
*///? }
object Vibrancy {
    const val MOD_ID = "vibrancy"

    @JvmStatic
    fun id(path: String) = Identifier.fromNamespaceAndPath(MOD_ID, path)

    //? if fabric {
    @JvmField
    val geometryShaderType = ShaderType.VIBRANCY_GEOMETRY
    //? } elif neoforge {
    /*@JvmField
    val geometryShaderType = ShaderType.entries.first { it.name == "VIBRANCY_GEOMETRY" }
    *///? }

    @JvmField
    val materialAtlasLocation = id("textures/atlas/blocks/material.png")
    @JvmField
    val materialAtlasId = id("blocks/material")

    val drawContext by lazy { DrawContext.create() }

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
            //"transmission" -> mainSprite.contents().copyWithName(name)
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

    // public for neoforge LevelRendererMixin
    @JvmStatic
    fun startMain() {
        sectionsChangedThisFrame = 0
        drawCallsThisFrame = 0
        VibrancyDebugInfo.selectedLight = null
    }

    internal fun endExtraction() {
        EntityBuffer.clear()
        val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()
        allBlockLightStorages().forEach { it.collectDynamic(viewport) }
        SkyLight.collectDynamic(viewport)
    }

    internal fun afterOpaqueTerrain() {
        val cameraPos = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos
        val camera = CameraTransform(cameraPos.x, cameraPos.y, cameraPos.z)
        val target = Minecraft.getInstance().gameRenderer.mainRenderTarget()
        val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()

        allBlockLightStorages().forEach { it.render(camera, target, viewport, drawContext, false) }
        SkyLight.preRender(camera, drawContext)
        SkyLight.render(camera, target, drawContext, false)
    }

    internal fun afterTranslucentTerrain() {
        val cameraPos = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos
        val camera = CameraTransform(cameraPos.x, cameraPos.y, cameraPos.z)
        val target = Minecraft.getInstance().gameRenderer.mainRenderTarget()
        val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()

        allBlockLightStorages().forEach { it.render(camera, target, viewport, drawContext, true) }
        SkyLight.render(camera, target, drawContext, true)
    }

    internal fun afterTranslucentFeatures() {
        val cameraPos = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos
        val camera = CameraTransform(cameraPos.x, cameraPos.y, cameraPos.z)
        val target = Minecraft.getInstance().gameRenderer.mainRenderTarget()
        val viewport = (Minecraft.getInstance().gameRenderer.mainCamera().cullFrustum as ViewportProvider).`sodium$createViewport`()

        allBlockLightStorages().forEach { it.renderDynamic(camera, target, viewport, drawContext) }
    }

    internal fun clientStopping() {
        EntityBuffer.close()
        SkyLight.close()
        EmptyTexture.close()
        ShadowMap.empty.destroyBuffers()
    }

    internal fun initialize() = Unit
}