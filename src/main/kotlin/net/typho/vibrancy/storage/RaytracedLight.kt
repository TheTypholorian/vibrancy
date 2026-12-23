package net.typho.vibrancy.storage

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.PrimitiveTopology
import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import com.mojang.blaze3d.textures.GpuTexture
import net.caffeinemc.mods.sodium.api.texture.SpriteUtil
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.typho.vibrancy.BlockLightType
import net.typho.vibrancy.ThreadLocals
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.Vibrancy.isVisible
import net.typho.vibrancy.VibrancyRenderPipelines
import net.typho.vibrancy.ext.DrawContextExt
import net.typho.vibrancy.ext.SpriteContentsExt
import net.typho.vibrancy.mixin.collection.DefaultChunkRendererAccessor
import net.typho.vibrancy.mixin.collection.RenderRegionAccessor
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.storage.EntityShadowBuffer.bake
import net.typho.vibrancy.util.ShadowMap
import org.joml.Vector4f
import java.awt.Rectangle
import java.nio.BufferOverflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.*
import kotlin.math.ceil

open class RaytracedLight(
    @JvmField
    val pos: BlockPos,
    @JvmField
    val state: BlockState,
    @JvmField
    val info: BlockLightType.Raytraced.Info = BlockLightType.Raytraced.registry[state]!!
) : AutoCloseable {
    companion object {
        const val HIGH_QUALITY_RADIUS = 9
        const val TEXTURE_SIZE = HIGH_QUALITY_RADIUS * 16
        const val MAX_LIGHT_RADIUS = 16 // TODO

        var count = 0
            private set
    }

    // debug info
    @JvmField
    var numCollects = 0
    @JvmField
    var numUpdates = 0

    // dirt
    @JvmField
    var collectDirty = true
    @JvmField
    var updateDirty = true // TODO adding new sections doesn't need to full redraw, just draw the new section without clearing

    @JvmField
    val shadowMap = ShadowMap(
        TEXTURE_SIZE,
        TEXTURE_SIZE,
        GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING or GpuTexture.USAGE_CUBEMAP_COMPATIBLE,
        GpuFormat.D16_UNORM,
        "Raytraced light shadow map at $pos",
        6
    )
    var dynamicShadowMap: RenderTarget? = null
        private set
    @JvmField
    val batches = mutableMapOf<RenderRegion, BatchGroup>()
    var animatedTextures: Collection<TextureAtlasSprite> = listOf()
        protected set
    var sections: Map<RenderRegion, List<RenderSection>> = mapOf()
        protected set
    var dynamic: List<EntityShadowBuffer.Instance> = listOf()
        protected set
    val numShadowMaps: Int
        get() {
            var count = 1

            dynamicShadowMap?.let { count++ }

            return count
        }
    val numTranslucentShadowMaps: Int
        get() {
            var count = 0

            shadowMap.translucent?.let { count++ }

            return count
        }
    @JvmField
    val infoBuffer = RenderSystem.getDevice().createBuffer(
        { "Raytraced light info at $pos" },
        GpuBuffer.USAGE_UNIFORM,
        ByteBuffer.allocateDirect(32)
            .order(ByteOrder.nativeOrder())
            .putFloat(info.color.x())
            .putFloat(info.color.y())
            .putFloat(info.color.z())
            .putFloat(info.radius)
            .putFloat(info.offset.x())
            .putFloat(info.offset.y())
            .putFloat(info.offset.z())
            .putFloat(0f) // padding
            .flip()
    )

    init {
        count++
    }

    override fun close() {
        count--
        shadowMap.close()
        dynamicShadowMap?.destroyBuffers()
        batches.forEach { [region, group] -> group.close() }
        infoBuffer.close()
    }

    class BatchGroup(
        @JvmField
        val solid: MultiDrawBatch?,
        @JvmField
        val translucent: MultiDrawBatch?
    ) : AutoCloseable {
        companion object {
            var count = 0
                private set
        }

        init {
            count++
        }

        override fun close() {
            count--
            solid?.delete()
            translucent?.delete()
        }
    }

    fun isCulled(viewport: Viewport): Boolean {
        return !sections.any { [region, sections] -> sections.any { it.isVisible(viewport) } }
    }

    fun collect() {
        val textures = mutableMapOf<Identifier, TextureAtlasSprite>()
        val transmissionAtlas = Minecraft.getInstance().atlasManager.getAtlasOrThrow(Vibrancy.transmissionAtlasId)
        val sectionManager = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`()
        val sections = mutableMapOf<RenderRegion, MutableList<RenderSection>>()

        val radius = ceil(info.radius).toInt()
        for (x in ((pos.x - radius) / 16)..((pos.x + radius) / 16)) {
            for (y in ((pos.y - radius) / 16)..((pos.y + radius) / 16)) {
                for (z in ((pos.z - radius) / 16)..((pos.z + radius) / 16)) {
                    val region = sectionManager.regions.getForChunk(x, y, z) ?: continue
                    val section = (region as RenderRegionAccessor).`vibrancy$sections`()[LocalSectionIndex.pack(x, y, z)] ?: continue
                    sections.computeIfAbsent(region) { mutableListOf() }.add(section)
                }
            }
        }

        this.sections = sections

        sections.forEach { [region, sections] ->
            sections.forEach { section ->
                section.region.getAnimatedSprites(section.sectionIndex)?.let { sprites ->
                    sprites.forEach { sprite ->
                        if ((sprite.contents() as SpriteContentsExt).`vibrancy$isMeaningfullyAnimated`()) {
                            textures.computeIfAbsent(sprite.contents().name()) { transmissionAtlas.getSprite(it) }
                        }
                    }
                }
            }
        }

        animatedTextures = textures.values

        fun createBatch(region: RenderRegion, sections: List<RenderSection>, vararg passes: TerrainRenderPass): MultiDrawBatch? {
            var batch: MultiDrawBatch? = null
            val capacity = sections.size * passes.size * ModelQuadFacing.COUNT

            if (sections.isNotEmpty()) {
                for (pass in passes) {
                    val storage = region.getStorage(pass) ?: continue
                    val useCulling = !(pass.isTranslucent || pass.supportsFragmentDiscard())

                    for (section in sections) {
                        val pMeshData = storage.getDataPointer(section.sectionIndex)
                        var mask = SectionRenderDataUnsafe.getSliceMask(pMeshData)

                        if (useCulling) {
                            mask = mask and DefaultChunkRenderer.getVisibleFaces(pos.x, pos.y, pos.z, section.chunkX, section.chunkY, section.chunkZ)
                        }

                        if (mask != 0) {
                            if (batch == null) {
                                batch = MultiDrawBatch.newBatch(capacity)
                            }

                            if (batch.size >= capacity) {
                                throw BufferOverflowException()
                            }

                            DefaultChunkRendererAccessor.`vibrancy$addSharedIndexedDrawCommands`(batch, pMeshData, mask)
                        }
                    }
                }
            }

            return batch
        }

        batches.forEach { it.value.close() }
        batches.clear()

        sections.forEach { [region, sections] ->
            batches[region] = BatchGroup(
                createBatch(region, sections, DefaultTerrainRenderPasses.SOLID, DefaultTerrainRenderPasses.CUTOUT),
                createBatch(region, sections, DefaultTerrainRenderPasses.TRANSLUCENT)
            )
        }
    }

    fun updateShadowMap(pipeline: RenderPipeline, texture: RenderTarget, name: String, context: DrawContext, draw: (pass: RenderPass, face: Int) -> Unit): Boolean {
        RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(texture.colorTexture!!, Vector4f(0f), texture.depthTexture!!, 1.0)

        repeat(6) { face ->
            ThreadLocals.currentViewport.set(Rectangle(face * TEXTURE_SIZE, 0, TEXTURE_SIZE, TEXTURE_SIZE))
            RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                { "Update $name shadow map at $pos (face $face)" },
                texture.colorTextureView!!,
                Optional.empty(),
                texture.depthTextureView!!,
                OptionalDouble.empty()
            ).use { pass ->
                pass.setPipeline(pipeline)
                context.setContext(pass, pipeline)
                pass.bindTexture(
                    "u_BlockTex",
                    @Suppress("DEPRECATION")
                    Minecraft.getInstance().textureManager.getTexture(Vibrancy.transmissionAtlasLocation).textureView,
                    RenderSystem.getSamplerCache().getSampler(
                        AddressMode.CLAMP_TO_EDGE,
                        AddressMode.CLAMP_TO_EDGE,
                        FilterMode.NEAREST,
                        FilterMode.NEAREST,
                        false
                    )
                )
                pass.setUniform(
                    "u_Globals",
                    (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor)
                        .`vibrancy$uniformBufferManager`()
                        .uniformBuffer
                )

                pass.setUniform("u_LightInfo", infoBuffer)

                draw(pass, face)
            }
        }

        ThreadLocals.currentViewport.remove()

        return true
    }

    fun updateDynamicShadowMap(camera: CameraTransform, context: DrawContext) {
        context as DrawContextExt

        if (dynamic.isNotEmpty()) {
            val dynamicShadowMap = dynamicShadowMap ?: TextureTarget(
                "Dynamic raytraced light shadow map at $pos",
                TEXTURE_SIZE * 6,
                TEXTURE_SIZE,
                true,
                GpuFormat.RGBA8_UNORM
            ).also { dynamicShadowMap = it }
            val materialSampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE,
                AddressMode.CLAMP_TO_EDGE,
                FilterMode.NEAREST,
                FilterMode.NEAREST,
                true
            )

            val dynamic = dynamic.bake()

            repeat(6) { face ->
                ThreadLocals.currentViewport.set(Rectangle(face * TEXTURE_SIZE, 0, TEXTURE_SIZE, TEXTURE_SIZE))
                updateShadowMap(VibrancyRenderPipelines.raytracedLightDynamicShadowMap, dynamicShadowMap, "dynamic solid", context) { pass, face ->
                    context.`vibrancy$cameraFace`(
                        0,
                        (camera.intX - pos.x) + camera.fracX,
                        (camera.intY - pos.y) + camera.fracY,
                        (camera.intZ - pos.z) + camera.fracZ,
                        face
                    )

                    val indexBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
                    pass.setVertexBuffer(0, EntityShadowBuffer.vertexBuffer.slice())
                    pass.setIndexBuffer(indexBuffer.getBuffer(dynamic.batches.values.maxOf { it.maxElementCount }), indexBuffer.type())

                    for ([texture, batch] in dynamic.batches) {
                        pass.bindTexture("u_BlockTex", Minecraft.getInstance().textureManager.getTexture(texture).textureView, materialSampler)

                        batch.draw(context)
                        Vibrancy.drawCallsThisFrame++
                    }
                }
            }

            ThreadLocals.currentViewport.remove()
        }
    }

    fun updateShadowMap(context: DrawContext) {
        context as DrawContextExt

        if (batches.isNotEmpty()) {
            if (batches.any { it.value.solid != null }) {
                updateShadowMap(VibrancyRenderPipelines.raytracedLightShadowMap, shadowMap.solid, "solid", context) { pass, face ->
                    context.`vibrancy$face`(12, face)

                    for ([region, group] in batches) {
                        val batch = group.solid ?: continue
                        val resources = region.resources ?: continue

                        val indexBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
                        pass.setVertexBuffer(0, resources.geometryBuffer.slice())
                        pass.setIndexBuffer(indexBuffer.getBuffer(batch.maxElementCount), indexBuffer.type())

                        context.`vibrancy$region`(
                            0,
                            region.originX - pos.x,
                            region.originY - pos.y,
                            region.originZ - pos.z
                        )

                        batch.draw(context)
                        Vibrancy.drawCallsThisFrame++
                    }
                }
            }

            if (batches.any { it.value.translucent != null }) {
                updateShadowMap(VibrancyRenderPipelines.raytracedLightShadowMap, shadowMap.translucentOrNew(), "translucent", context) { pass, face ->
                    context.`vibrancy$face`(12, face)

                    for ([region, group] in batches) {
                        val batch = group.translucent ?: continue
                        val resources = region.resources ?: continue

                        val indexBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
                        pass.setVertexBuffer(0, resources.geometryBuffer.slice())
                        pass.setIndexBuffer(indexBuffer.getBuffer(batch.maxElementCount), indexBuffer.type())

                        context.`vibrancy$region`(
                            0,
                            region.originX - pos.x,
                            region.originY - pos.y,
                            region.originZ - pos.z
                        )

                        batch.draw(context)
                        Vibrancy.drawCallsThisFrame++
                    }
                }
            }
        }
    }

    fun render(pass: RenderPass, camera: CameraTransform, viewport: Viewport, context: DrawContext): Boolean {
        context as DrawContextExt

        if (isCulled(viewport)) {
            return false
        }

        @Suppress("UnstableApiUsage")
        animatedTextures.forEach { SpriteUtil.INSTANCE.markSpriteActive(it) }

        val shadowSampler = RenderSystem.getSamplerCache().getSampler(
            AddressMode.CLAMP_TO_EDGE,
            AddressMode.CLAMP_TO_EDGE,
            FilterMode.LINEAR, // TODO
            FilterMode.LINEAR,
            true
        )
        pass.bindTexture("u_ShadowTex", shadowMap.solid.depthTextureView!!, shadowSampler)
        //val translucent = shadowMap.translucent ?: ShadowMap.emptyPointLightMap
        //pass.bindTexture("u_TranslucentColorTex", translucent.colorTextureView!!, shadowSampler)
        //pass.bindTexture("u_TranslucentDepthTex", translucent.depthTextureView!!, shadowSampler)
        //pass.bindTexture("u_DynamicShadowTex", (dynamicShadowMap ?: ShadowMap.emptyPointLightMap).depthTextureView!!, shadowSampler)

        // TODO translucent dynamic shadows

        context.`vibrancy$camera`(
            0,
            (camera.intX - pos.x) + camera.fracX,
            (camera.intY - pos.y) + camera.fracY,
            (camera.intZ - pos.z) + camera.fracZ
        )
        pass.setUniform("u_LightInfo", infoBuffer)

        for ([region, group] in batches) {
            val batch = group.solid ?: continue // TODO render on translucent
            val resources = region.resources ?: continue

            val indexBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
            pass.setVertexBuffer(0, resources.geometryBuffer.slice())
            pass.setIndexBuffer(indexBuffer.getBuffer(batch.maxElementCount), indexBuffer.type())

            context.`vibrancy$worldRegion`(
                16,
                (region.originX - camera.intX) - camera.fracX,
                (region.originY - camera.intY) - camera.fracY,
                (region.originZ - camera.intZ) - camera.fracZ,
                region.originX - pos.x,
                region.originY - pos.y,
                region.originZ - pos.z
            )

            batch.draw(context)
            Vibrancy.drawCallsThisFrame++
        }

        return true
    }

    fun collectDynamic(viewport: Viewport) {
        val level = Minecraft.getInstance().level ?: return
        val entities = level.getEntities(null, AABB.ofSize(Vec3.atCenterOf(pos), info.radius * 2.0, info.radius * 2.0, info.radius * 2.0))
        val blockEntities = mutableListOf<BlockPos>()

        val radius = ceil(info.radius).toInt().coerceAtMost(8)
        val radiusSquared = info.radius * info.radius
        for (x in ((pos.x - radius) shr 4)..((pos.x + radius) shr 4)) {
            for (z in ((pos.z - radius) shr 4)..((pos.z + radius) shr 4)) {
                @Suppress("UNNECESSARY_SAFE_CALL")
                level.getChunk(x, z)?.let { it.blockEntities.keys.filterTo(blockEntities) { it.distSqr(pos) < radiusSquared } }
            }
        }

        dynamic = entities.mapNotNull { EntityShadowBuffer.getOrRender(it) } + blockEntities.mapNotNull { EntityShadowBuffer.getOrRender(it, viewport) }
    }

    fun renderDynamic(pass: RenderPass, camera: CameraTransform, context: DrawContext) {
        context as DrawContextExt

        val dynamic = dynamic.filter { it.isVisible }.bake()

        if (dynamic.batches.isEmpty()) {
            return
        }

        val shadowSampler = RenderSystem.getSamplerCache().getSampler(
            AddressMode.CLAMP_TO_EDGE,
            AddressMode.CLAMP_TO_EDGE,
            FilterMode.LINEAR, // TODO
            FilterMode.LINEAR,
            true
        )
        val materialSampler = RenderSystem.getSamplerCache().getSampler(
            AddressMode.CLAMP_TO_EDGE,
            AddressMode.CLAMP_TO_EDGE,
            FilterMode.NEAREST,
            FilterMode.NEAREST,
            true
        )

        pass.bindTexture("u_ShadowTex", shadowMap.solid.depthTextureView!!, shadowSampler)
        //val translucent = shadowMap.translucent ?: ShadowMap.emptyPointLightMap
        //pass.bindTexture("u_TranslucentColorTex", translucent.colorTextureView!!, shadowSampler)
        //pass.bindTexture("u_TranslucentDepthTex", translucent.depthTextureView!!, shadowSampler)
        //pass.bindTexture("u_DynamicShadowTex", (dynamicShadowMap ?: ShadowMap.emptyPointLightMap).depthTextureView!!, shadowSampler)

        context.`vibrancy$camera`(
            0,
            (camera.intX - pos.x) + camera.fracX,
            (camera.intY - pos.y) + camera.fracY,
            (camera.intZ - pos.z) + camera.fracZ
        )
        pass.setUniform("u_LightInfo", infoBuffer)

        val indexBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
        pass.setVertexBuffer(0, EntityShadowBuffer.vertexBuffer.slice())
        pass.setIndexBuffer(indexBuffer.getBuffer(dynamic.batches.values.maxOf { it.maxElementCount }), indexBuffer.type())

        for ([texture, batch] in dynamic.batches) {
            pass.bindTexture("u_BlockTex", Minecraft.getInstance().textureManager.getTexture(texture).textureView, materialSampler)
            pass.bindTexture("u_MaterialTex", Vibrancy.getOverlayTexture(texture, "material", false)?.textureView ?: Vibrancy.emptyTexture, materialSampler)

            batch.draw(context)
            Vibrancy.drawCallsThisFrame++
        }
    }
}