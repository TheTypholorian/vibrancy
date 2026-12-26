package net.typho.vibrancy.storage

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.PrimitiveTopology
import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderPassDescriptor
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
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.core.BlockPos
import net.minecraft.data.AtlasIds
import net.minecraft.resources.Identifier
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.typho.vibrancy.BlockLightType
import net.typho.vibrancy.EmptyTexture
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.Vibrancy.isVisible
import net.typho.vibrancy.VibrancyRenderPipelines
import net.typho.vibrancy.ext.DrawContextExt
import net.typho.vibrancy.ext.SpriteContentsExt
import net.typho.vibrancy.mixin.collection.RenderRegionAccessor
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.storage.EntityBuffer.bake
import net.typho.vibrancy.util.CubeMapTarget
import net.typho.vibrancy.util.ShadowMap
import org.joml.Vector4f
import java.nio.BufferOverflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.*
import kotlin.math.ceil

open class RaytracedLight(
    @JvmField
    val level: Level,
    @JvmField
    val pos: BlockPos,
    @JvmField
    val state: BlockState,
    @JvmField
    val info: BlockLightType.Raytraced.Info
) : AutoCloseable {
    companion object {
        const val HIGH_QUALITY_RADIUS = 9
        const val TEXTURE_SIZE = HIGH_QUALITY_RADIUS * 16

        const val DYNAMIC_HIGH_QUALITY_RADIUS = 5
        const val DYNAMIC_TEXTURE_SIZE = DYNAMIC_HIGH_QUALITY_RADIUS * 16

        const val TRANSLUCENT_HIGH_QUALITY_RADIUS = 3
        const val TRANSLUCENT_TEXTURE_SIZE = TRANSLUCENT_HIGH_QUALITY_RADIUS * 16

        const val MAX_LIGHT_RADIUS = 16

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
    var updateDirty = true

    @JvmField
    val shadowMap = ShadowMap.Cube(
        TEXTURE_SIZE,
        TRANSLUCENT_TEXTURE_SIZE,
        GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING,
        "Raytraced light shadow map at $pos"
    )
    var dynamicShadowMap: CubeMapTarget? = null
        private set
    @JvmField
    val batches = mutableMapOf<RenderRegion, BatchGroup>()
    var animatedTextures: Collection<TextureAtlasSprite> = listOf()
        protected set
    var sections: Map<RenderRegion, List<RenderSection>> = mapOf()
        protected set
    var dynamic: List<EntityBuffer.Instance> = listOf()
        protected set
    val numShadowMaps: Int
        get() = 1
    val numTranslucentShadowMaps: Int
        get() {
            var count = 0

            shadowMap.translucent?.let { count++ }

            return count
        }
    @JvmField
    val infoBuffer = RenderSystem.getDevice().createBuffer(
        { "Raytraced light info at $pos" },
        infoBufferUsage(),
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

    protected open fun infoBufferUsage() = GpuBuffer.USAGE_UNIFORM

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

    open fun isEnabled() = true

    open fun isShadowMapPersistentlyDirty() = animatedTextures.isNotEmpty()

    open fun isCulled(viewport: Viewport): Boolean {
        if (!isEnabled()) {
            return true
        }

        return !sections.any { [region, sections] -> sections.any { it.isVisible(viewport) } }
    }

    open fun collect() {
        val textures = mutableMapOf<Identifier, TextureAtlasSprite>()
        val blockAtlas = Minecraft.getInstance().atlasManager.getAtlasOrThrow(AtlasIds.BLOCKS)
        val sectionManager = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`()
        val sections = mutableMapOf<RenderRegion, MutableList<RenderSection>>()

        val radius = ceil(info.radius).toInt()
        for (x in Math.floorDiv(pos.x - radius, 16)..Math.floorDiv(pos.x + radius, 16)) {
            for (y in Math.floorDiv(pos.y - radius, 16)..Math.floorDiv(pos.y + radius, 16)) {
                for (z in Math.floorDiv(pos.z - radius, 16)..Math.floorDiv(pos.z + radius, 16)) {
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
                            textures.computeIfAbsent(sprite.contents().name()) { blockAtlas.getSprite(it) }
                        }
                    }
                }
            }
        }

        animatedTextures = textures.values

        fun createBatch(region: RenderRegion, sections: List<RenderSection>, passes: List<TerrainRenderPass>): MultiDrawBatch? {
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

                            Vibrancy.addDrawCommands(batch, pMeshData, mask)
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
                createBatch(region, sections, Vibrancy.solidPasses),
                createBatch(region, sections, Vibrancy.translucentPasses)
            )
        }
    }

    open fun updateShadowMap(pipeline: RenderPipeline, target: CubeMapTarget, name: String, context: DrawContext, draw: (pass: RenderPass) -> Unit): Boolean {
        RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            RenderPassDescriptor.create { "Update $name shadow map at $pos" }.apply {
                target.colorTextureView?.let { withColorAttachment(it, Optional.of(Vector4f(0f))) }
                target.depthTextureView?.let { withDepthAttachment(it, OptionalDouble.of(1.0)) }
                withRenderArea(RenderPass.RenderArea(0, 0, target.width, target.height))
            }
        ).use { pass ->
            pass.setPipeline(pipeline)
            context.setContext(pass, pipeline)
            pass.bindTexture(
                "u_BlockTex",
                @Suppress("DEPRECATION")
                Minecraft.getInstance().textureManager.getTexture(TextureAtlas.LOCATION_BLOCKS).textureView,
                RenderSystem.getSamplerCache().getSampler(
                    AddressMode.CLAMP_TO_EDGE,
                    AddressMode.CLAMP_TO_EDGE,
                    FilterMode.NEAREST,
                    FilterMode.NEAREST,
                    true
                )
            )
            pass.setUniform(
                "u_Globals",
                (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor)
                    .`vibrancy$uniformBufferManager`()
                    .uniformBuffer
            )

            pass.setUniform("u_LightInfo", infoBuffer)

            draw(pass)
        }

        return true
    }

    open fun updateDynamicShadowMap(camera: CameraTransform, context: DrawContext): Boolean {
        context as DrawContextExt

        if (dynamic.isNotEmpty()) {
            val dynamicShadowMap = dynamicShadowMap ?: CubeMapTarget(
                "Raytraced light dynamic shadow map at $pos",
                DYNAMIC_TEXTURE_SIZE,
                false,
                true,
                GpuFormat.RGBA8_UNORM,
                GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING or GpuTexture.USAGE_CUBEMAP_COMPATIBLE,
            ).also { dynamicShadowMap = it }
            val materialSampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE,
                AddressMode.CLAMP_TO_EDGE,
                FilterMode.NEAREST,
                FilterMode.NEAREST,
                true
            )

            val dynamic = dynamic.bake()
            val sequentialBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
            val indexBuffer = sequentialBuffer.getBuffer(dynamic.batches.values.maxOf { it.maxElementCount })

            updateShadowMap(VibrancyRenderPipelines.raytracedLightDynamicShadowMap, dynamicShadowMap, "dynamic", context) { pass ->
                context.`vibrancy$camera`(
                    0,
                    (camera.intX - pos.x) + camera.fracX,
                    (camera.intY - pos.y) + camera.fracY,
                    (camera.intZ - pos.z) + camera.fracZ
                )

                pass.setVertexBuffer(0, EntityBuffer.get().slice())
                pass.setIndexBuffer(indexBuffer, sequentialBuffer.type())

                for ([texture, batch] in dynamic.batches) {
                    pass.bindTexture("u_BlockTex", texture.texture.textureView, materialSampler)

                    batch.draw(context)
                    Vibrancy.drawCallsThisFrame++
                }
            }

            dynamic.close()

            return true
        }

        return false
    }

    open fun updateShadowMap(context: DrawContext) {
        context as DrawContextExt

        if (batches.isNotEmpty()) {
            if (batches.any { it.value.solid != null }) {
                val sequentialBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
                val indexBuffer = sequentialBuffer.getBuffer(batches.values.maxOf { it.solid?.maxElementCount ?: 0 })

                updateShadowMap(VibrancyRenderPipelines.raytracedLightShadowMap, shadowMap.solid, "solid", context) { pass ->
                    for ([region, group] in batches) {
                        val batch = group.solid ?: continue
                        val resources = region.resources ?: continue

                        pass.setVertexBuffer(0, resources.geometryBuffer.slice())
                        pass.setIndexBuffer(indexBuffer, sequentialBuffer.type())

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
                val sequentialBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
                val indexBuffer = sequentialBuffer.getBuffer(batches.values.maxOf { it.translucent?.maxElementCount ?: 0 })

                updateShadowMap(VibrancyRenderPipelines.raytracedLightTranslucentShadowMap, shadowMap.translucentOrNew(), "translucent", context) { pass ->
                    for ([region, group] in batches) {
                        val batch = group.translucent ?: continue
                        val resources = region.resources ?: continue

                        pass.setVertexBuffer(0, resources.geometryBuffer.slice())
                        pass.setIndexBuffer(indexBuffer, sequentialBuffer.type())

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

    open fun render(pass: RenderPass, camera: CameraTransform, viewport: Viewport, context: DrawContext, translucent: Boolean, dynamic: Boolean): Boolean {
        context as DrawContextExt

        if (isCulled(viewport)) {
            return false
        }

        if (dynamic != (this.dynamic.isNotEmpty() && dynamicShadowMap != null)) {
            return false
        }

        @Suppress("UnstableApiUsage")
        animatedTextures.forEach { SpriteUtil.INSTANCE.markSpriteActive(it) }

        val shadowSampler = RenderSystem.getSamplerCache().getSampler(
            AddressMode.CLAMP_TO_EDGE,
            AddressMode.CLAMP_TO_EDGE,
            FilterMode.LINEAR,
            FilterMode.LINEAR,
            true
        )

        shadowMap.bind(pass, "u_ShadowMap", shadowSampler)

        if (dynamic) {
            pass.bindTexture("u_DynamicShadowMap", dynamicShadowMap!!.depthTextureView!!, shadowSampler)
        }

        context.`vibrancy$camera`(
            0,
            (camera.intX - pos.x) + camera.fracX,
            (camera.intY - pos.y) + camera.fracY,
            (camera.intZ - pos.z) + camera.fracZ
        )
        pass.setUniform("u_LightInfo", infoBuffer)

        for ([region, group] in batches) {
            val batch = (if (translucent) group.translucent else group.solid) ?: continue
            val resources = region.resources ?: continue

            pass.setVertexBuffer(0, resources.geometryBuffer.slice())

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

    open fun collectDynamic(viewport: Viewport) {
        dynamic = listOf()

        if (viewport.blockCoord.distSqr(pos) > 32 * 32) { // TODO
            return
        }

        val level = Minecraft.getInstance().level ?: return
        val entities = level.getEntities(null, AABB.ofSize(Vec3.atCenterOf(pos), info.radius.toDouble(), info.radius.toDouble(), info.radius.toDouble())) // intentionally half radius
        val blockEntities = mutableListOf<BlockPos>()

        val radius = ceil(info.radius).toInt().coerceAtMost(8)
        val radiusSquared = radius * radius
        for (x in ((pos.x - radius) shr 4)..((pos.x + radius) shr 4)) {
            for (z in ((pos.z - radius) shr 4)..((pos.z + radius) shr 4)) {
                @Suppress("UNNECESSARY_SAFE_CALL")
                level.getChunk(x, z)?.let { chunk ->
                    chunk.blockEntities.filterValues {
                        Minecraft.getInstance().blockEntityRenderDispatcher.getRenderer<BlockEntity, BlockEntityRenderState>(it) != null
                    }.keys.filterTo(blockEntities) {
                        it.distSqr(pos) < radiusSquared
                    }
                }
            }
        }

        dynamic = entities.mapNotNull { EntityBuffer.getOrRender(it) } + blockEntities.mapNotNull { EntityBuffer.getOrRender(it, viewport) }
    }

    open fun renderDynamic(pass: RenderPass, camera: CameraTransform, viewport: Viewport, context: DrawContext) {
        context as DrawContextExt

        if (isCulled(viewport)) {
            return
        }

        val dynamicShadowMap = dynamicShadowMap ?: return

        val dynamic = dynamic.filter { it.isVisible }.bake()

        if (dynamic.batches.isEmpty()) {
            return
        }

        val batches = dynamic.batches.mapKeys { [texture, batch] ->
            texture.texture to Vibrancy.getOverlayTexture(texture.location, "material", false)
        }

        val shadowSampler = RenderSystem.getSamplerCache().getSampler(
            AddressMode.CLAMP_TO_EDGE,
            AddressMode.CLAMP_TO_EDGE,
            FilterMode.LINEAR,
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

        shadowMap.bind(pass, "u_ShadowMap", shadowSampler)
        pass.bindTexture("u_DynamicShadowMap", dynamicShadowMap.depthTextureView!!, shadowSampler)

        context.`vibrancy$camera`(
            0,
            (camera.intX - pos.x) + camera.fracX,
            (camera.intY - pos.y) + camera.fracY,
            (camera.intZ - pos.z) + camera.fracZ
        )
        pass.setUniform("u_LightInfo", infoBuffer)

        pass.setVertexBuffer(0, EntityBuffer.get().slice())

        for ([texture, batch] in batches) {
            pass.bindTexture("u_BlockTex", texture.first.textureView, materialSampler)
            pass.bindTexture("u_MaterialTex", texture.second?.textureView ?: EmptyTexture.view, materialSampler)

            batch.draw(context)
            Vibrancy.drawCallsThisFrame++
        }

        dynamic.close()
    }
}