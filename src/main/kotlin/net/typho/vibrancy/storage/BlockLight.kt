package net.typho.vibrancy.storage

import com.mojang.blaze3d.opengl.GlStateManager
import com.mojang.blaze3d.opengl.GlRenderPass
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import com.mojang.blaze3d.textures.GpuTexture
import com.mojang.blaze3d.textures.GpuTextureView
import com.mojang.blaze3d.textures.TextureFormat
import io.netty.util.CharsetUtil.encoder
import net.caffeinemc.mods.sodium.api.texture.SpriteUtil
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlIndexType
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.fabricmc.fabric.api.networking.v1.PlayerLookup
import net.fabricmc.fabric.api.networking.v1.PlayerLookup.level
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.commands.arguments.EntityArgument.entities
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.ext.SpriteContentsExt
import net.typho.vibrancy.mixin.collection.DefaultChunkRendererAccessor
import net.typho.vibrancy.mixin.collection.RenderRegionAccessor
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.mixin.render.GlCommandEncoderAccessor
import net.typho.vibrancy.mixin.render.GlRenderPassAccessor
import net.typho.vibrancy.mixin.render.GlVertexArrayTessellationAccessor
import net.typho.vibrancy.mixin.render.RenderPassAccessor
import net.typho.vibrancy.mixin.render.RenderSectionManagerAccessor
import net.typho.vibrancy.storage.EntityShadowBuffer.condense
import net.typho.vibrancy.util.ShadowMap
import org.lwjgl.opengl.GL11.GL_BACK
import org.lwjgl.opengl.GL11.GL_FRONT
import org.lwjgl.opengl.GL11.GL_TRIANGLES
import org.lwjgl.opengl.GL11.glCullFace
import org.lwjgl.opengl.GL20.glGetUniformLocation
import org.lwjgl.opengl.GL20.glUniform3f
import org.lwjgl.opengl.GL20.glUniform3i
import org.lwjgl.opengl.GL30.glUniform1ui
import org.lwjgl.opengl.GL32.nglMultiDrawElementsBaseVertex
import java.nio.BufferOverflowException
import java.util.OptionalDouble
import java.util.OptionalInt
import kotlin.collections.component2
import kotlin.compareTo

open class BlockLight(
    @JvmField
    val pos: BlockPos,
    @JvmField
    val state: BlockState
) : AutoCloseable {
    companion object {
        const val TEXTURE_SIZE = 144
        const val LIGHT_RADIUS = 16 // TODO

        const val COLLECT_DIRTY_TO_BATCH_CLEAR = 0b1
        const val COLLECT_DIRTY_TO_SECTION_CHANGE = 0b10

        // TODO make a better way to create a depth-only fbo that doesn't cause memory leaks
        @JvmField
        val dummyColorShadowMap = RenderSystem.getDevice().createTexture(
            { "Dummy point light shadow map (color)" },
            GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING,
            TextureFormat.RGBA8,
            TEXTURE_SIZE * 6,
            TEXTURE_SIZE,
            1,
            1
        )
        @JvmField
        val dummyColorShadowMapView = RenderSystem.getDevice().createTextureView(dummyColorShadowMap)
        var count = 0
            private set
    }

    // debug info
    @JvmField
    var numCollectsToBatchClear = 0
    @JvmField
    var numCollectsToSectionChange = 0
    @JvmField
    var numGenerates = 0

    // dirt
    @JvmField
    var collectDirty = COLLECT_DIRTY_TO_SECTION_CHANGE
    @JvmField
    var generateDirty = true // TODO adding new sections doesn't need to full redraw, just draw the new section without clearing

    @JvmField
    val shadowMap = ShadowMap(TEXTURE_SIZE * 6, TEXTURE_SIZE, "Point light shadow map at $pos")
    var dynamicShadowMap: ShadowMap? = null
    	private set
    @JvmField
    val batches = mutableMapOf<RenderRegion, BatchGroup>()
    var animatedTextures: Collection<TextureAtlasSprite> = listOf()
        protected set
    var sections: Map<RenderRegion, List<RenderSection>> = mapOf()
        protected set
    var dynamic: Map<Identifier, List<MultiDrawBatch>> = mapOf()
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

            shadowMap.translucentTexture?.let { count++ }
            dynamicShadowMap?.translucentTexture?.let { count++ }

            return count
        }

    init {
        count++
    }

    override fun close() {
        count--
        shadowMap.close()
        dynamicShadowMap?.close()
        batches.forEach { (region, group) -> group.close() }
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

    fun isCulled(sectionManager: RenderSectionManager, viewport: Viewport): Boolean {
        if (sections.isEmpty()) {
            return true
        }

        val tree = (sectionManager as RenderSectionManagerAccessor).`vibrancy$renderTree`() ?: return false

        return !sections.any { (region, sections) ->
            sections.any {
                !it.isInvisible && viewport.isBoxVisible(it.centerX, it.centerY, it.centerZ) && tree.tree.isSectionPresent(it.chunkX, it.chunkY, it.chunkZ)
            }
        }
    }

    fun collect() {
        val textures = mutableMapOf<Identifier, TextureAtlasSprite>()
        val transmissionAtlas = Minecraft.getInstance().atlasManager.getAtlasOrThrow(Vibrancy.transmissionAtlasId)
        val sectionManager = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`()
        val sections = mutableMapOf<RenderRegion, MutableList<RenderSection>>()

        for (x in ((pos.x - LIGHT_RADIUS) / 16)..((pos.x + LIGHT_RADIUS) / 16)) {
            for (y in ((pos.y - LIGHT_RADIUS) / 16)..((pos.y + LIGHT_RADIUS) / 16)) {
                for (z in ((pos.z - LIGHT_RADIUS) / 16)..((pos.z + LIGHT_RADIUS) / 16)) {
                    val region = sectionManager.regions.getForChunk(x, y, z) ?: continue
                    val section = (region as RenderRegionAccessor).`vibrancy$sections`()[LocalSectionIndex.pack(x, y, z)] ?: continue
                    sections.computeIfAbsent(region) { mutableListOf() }.add(section)
                }
            }
        }

        this.sections = sections

        sections.forEach { (region, sections) ->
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
                                batch = MultiDrawBatch(capacity)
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

        sections.forEach { (region, sections) ->
            batches[region] = BatchGroup(
                createBatch(region, sections, DefaultTerrainRenderPasses.SOLID, DefaultTerrainRenderPasses.CUTOUT),
                createBatch(region, sections, DefaultTerrainRenderPasses.TRANSLUCENT)
            )
        }
    }

    fun generateShadowMap(pipeline: RenderPipeline, colorTexture: GpuTextureView, depthTexture: GpuTextureView, name: String, draw: (RenderPass, GlRenderPass, GlCommandEncoderAccessor) -> Unit): Boolean {
        RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            { "Generate $name shadow map at $pos" },
            colorTexture,
            OptionalInt.of(0),
            depthTexture,
            OptionalDouble.of(1.0)
        ).use { pass ->
            pass.setPipeline(pipeline)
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

            pass as RenderPassAccessor
            val backend = pass.`vibrancy$backend`()
            backend as GlRenderPass
            backend as GlRenderPassAccessor
            val encoder = backend.`vibrancy$encoder`()
            encoder as GlCommandEncoderAccessor

            if (!encoder.`vibrancy$trySetup`(backend, listOf())) {
                return false
            }

            glCullFace(GL_FRONT) // face winding order is inverted here for some reason

            draw(pass, backend, encoder)

            glCullFace(GL_BACK)
        }

        return true
    }

    fun generateDynamicShadowMap(camera: CameraTransform) {
        if (dynamic.isNotEmpty()) {
            val dynamicShadowMap = dynamicShadowMap ?: ShadowMap(TEXTURE_SIZE * 6, TEXTURE_SIZE, "Dynamic point light shadow map at $pos").also { dynamicShadowMap = it }
            val materialSampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE,
                AddressMode.CLAMP_TO_EDGE,
                FilterMode.NEAREST,
                FilterMode.NEAREST,
                true
            )

            val dynamic = dynamic.mapKeys { (texture, batches) -> Minecraft.getInstance().textureManager.getTexture(texture).textureView }

            generateShadowMap(Vibrancy.pointLightDynamicShadowMapPipeline, dummyColorShadowMapView, dynamicShadowMap.solidDepthView, "dynamic solid") { pass, backend, encoder ->
                glUniform3f(
                    glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_CameraPos"), // TODO
                    (camera.intX - pos.x) + camera.fracX,
                    (camera.intY - pos.y) + camera.fracY,
                    (camera.intZ - pos.z) + camera.fracZ
                )

                GlStateManager._glBindVertexArray(EntityShadowBuffer.vertexArray)
                val faceLocation = glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_Face") // TODO

                for ((texture, batches) in dynamic) {
                    pass.bindTexture("u_BlockTex", texture, materialSampler)

                    if (encoder.`vibrancy$trySetup`(backend, listOf())) {
                        batches.forEach { batch ->
                            repeat(6) { face ->
                                glUniform1ui(faceLocation, face)
                                nglMultiDrawElementsBaseVertex(
                                    GL_TRIANGLES,
                                    batch.pElementCount,
                                    GlIndexType.UNSIGNED_INT.formatId,
                                    batch.pElementPointer,
                                    batch.size,
                                    batch.pBaseVertex
                                )
                            }
                        }
                    } else {
                        // TODO
                    }
                }
            }
        }
    }

    fun generateShadowMap() {
        if (batches.isNotEmpty()) {
            if (batches.any { it.value.solid != null }) {
                generateShadowMap(Vibrancy.pointLightShadowMapPipeline, dummyColorShadowMapView, shadowMap.solidDepthView, "solid") { pass, backend, encoder ->
                    for ((region, group) in batches) {
                        val batch = group.solid ?: continue
                        val resources = region.resources ?: continue
                        val tessellation = resources.tessellation ?: continue
                        tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?

                        glUniform3i(
                            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_RelativeOffset"), // TODO
                            region.originX - pos.x,
                            region.originY - pos.y,
                            region.originZ - pos.z
                        )
                        GlStateManager._glBindVertexArray(tessellation.`vibrancy$array`().handle())

                        val faceLocation = glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_Face") // TODO

                        repeat(6) { face ->
                            glUniform1ui(faceLocation, face)
                            nglMultiDrawElementsBaseVertex(
                                tessellation.primitiveType.id,
                                batch.pElementCount,
                                GlIndexType.UNSIGNED_INT.formatId,
                                batch.pElementPointer,
                                batch.size,
                                batch.pBaseVertex
                            )
                        }
                    }
                }
            }

            if (batches.any { it.value.translucent != null }) {
                val translucentTexture = shadowMap.translucentLayerOrNew()
                generateShadowMap(Vibrancy.pointLightShadowMapPipeline, translucentTexture.colorView, translucentTexture.depthView, "translucent") { pass, backend, encoder ->
                    for ((region, group) in batches) {
                        val batch = group.translucent ?: continue
                        val resources = region.resources ?: continue
                        val tessellation = resources.indexedTessellation ?: continue
                        tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?

                        glUniform3i(
                            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_RelativeOffset"), // TODO
                            region.originX - pos.x,
                            region.originY - pos.y,
                            region.originZ - pos.z
                        )
                        GlStateManager._glBindVertexArray(tessellation.`vibrancy$array`().handle())

                        val faceLocation = glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_Face") // TODO

                        repeat(6) { face ->
                            glUniform1ui(faceLocation, face)
                            nglMultiDrawElementsBaseVertex(
                                tessellation.primitiveType.id,
                                batch.pElementCount,
                                GlIndexType.UNSIGNED_INT.formatId,
                                batch.pElementPointer,
                                batch.size,
                                batch.pBaseVertex
                            )
                        }
                    }
                }
            }
        }
    }

    fun render(pass: RenderPass, camera: CameraTransform, viewport: Viewport, sectionManager: RenderSectionManager): Boolean {
        if (isCulled(sectionManager, viewport)) {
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
        pass.bindTexture("u_ShadowTex", shadowMap.solidDepthView, shadowSampler)

        val translucentTexture = shadowMap.translucentTexture

        if (translucentTexture != null) {
            pass.bindTexture("u_TranslucentColorTex", translucentTexture.colorView, shadowSampler)
            pass.bindTexture("u_TranslucentDepthTex", translucentTexture.depthView, shadowSampler)
        }

        val dynamicShadowMap = dynamicShadowMap

        if (dynamicShadowMap != null && dynamic.isNotEmpty()) {
            pass.bindTexture("u_DynamicShadowTex", dynamicShadowMap.solidDepthView, shadowSampler)
        }

        // TODO translucent dynamic shadows

        pass as RenderPassAccessor
        val backend = pass.`vibrancy$backend`()
        backend as GlRenderPass
        backend as GlRenderPassAccessor
        val encoder = backend.`vibrancy$encoder`()
        encoder as GlCommandEncoderAccessor

        if (!encoder.`vibrancy$trySetup`(backend, listOf())) {
            return false
        }

        glUniform3f(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_CameraPos"), // TODO
            (camera.intX - pos.x) + camera.fracX,
            (camera.intY - pos.y) + camera.fracY,
            (camera.intZ - pos.z) + camera.fracZ
        )
        glUniform1ui(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_UseTranslucency"), // TODO
            if (translucentTexture == null) 0 else 1
        )
        glUniform1ui(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_UseDynamic"), // TODO
            if (dynamicShadowMap == null || dynamic.isEmpty()) 0 else 1
        )

        for ((region, group) in batches) {
            val batch = group.solid ?: continue // TODO render on translucent
            val resources = region.resources ?: continue
            val tessellation = resources.tessellation ?: continue
            tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?

            glUniform3f(
                glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_WorldOffset"), // TODO
                (region.originX - camera.intX) - camera.fracX,
                (region.originY - camera.intY) - camera.fracY,
                (region.originZ - camera.intZ) - camera.fracZ
            )
            glUniform3i(
                glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_RelativeOffset"), // TODO
                region.originX - pos.x,
                region.originY - pos.y,
                region.originZ - pos.z
            )
            GlStateManager._glBindVertexArray(tessellation.`vibrancy$array`().handle())
            nglMultiDrawElementsBaseVertex(
                tessellation.primitiveType.id,
                batch.pElementCount,
                GlIndexType.UNSIGNED_INT.formatId,
                batch.pElementPointer,
                batch.size,
                batch.pBaseVertex
            )
        }

        return true
    }

    fun collectDynamic() {
        val level = Minecraft.getInstance().level ?: return
        val entities = level.getEntities(null, AABB.ofSize(pos.center, LIGHT_RADIUS * 2.0, LIGHT_RADIUS * 2.0, LIGHT_RADIUS * 2.0))
        val blockEntities = mutableListOf<BlockPos>()

        for (x in ((pos.x - LIGHT_RADIUS) shr 4)..((pos.x + LIGHT_RADIUS) shr 4)) {
            for (z in ((pos.z - LIGHT_RADIUS) shr 4)..((pos.z + LIGHT_RADIUS) shr 4)) {
                @Suppress("UNNECESSARY_SAFE_CALL")
                level.getChunk(x, z)?.let { it.blockEntities.keys.filterTo(blockEntities) { it.distSqr(pos) < LIGHT_RADIUS * LIGHT_RADIUS } }
            }
        }

        dynamic = (entities.mapNotNull { EntityShadowBuffer.getOrRender(it) } + blockEntities.mapNotNull { EntityShadowBuffer.getOrRender(it) }).condense()
    }

    fun renderDynamic(pass: RenderPass, camera: CameraTransform): Boolean {
        // TODO culling

        if (dynamic.isEmpty()) {
            return true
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
        pass.bindTexture("u_ShadowTex", shadowMap.solidDepthView, shadowSampler)

        val translucentTexture = shadowMap.translucentTexture

        if (translucentTexture != null) {
            pass.bindTexture("u_TranslucentColorTex", translucentTexture.colorView, shadowSampler)
            pass.bindTexture("u_TranslucentDepthTex", translucentTexture.depthView, shadowSampler)
        }

        val dynamicShadowMap = dynamicShadowMap

        if (dynamicShadowMap != null && dynamic.isNotEmpty()) {
            pass.bindTexture("u_DynamicShadowTex", dynamicShadowMap.solidDepthView, shadowSampler)
        }

        pass as RenderPassAccessor
        val backend = pass.`vibrancy$backend`()
        backend as GlRenderPass
        backend as GlRenderPassAccessor
        val encoder = backend.`vibrancy$encoder`()
        encoder as GlCommandEncoderAccessor

        if (!encoder.`vibrancy$trySetup`(backend, listOf())) {
            return false
        }

        glUniform1ui(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_UseTranslucency"), // TODO
            if (translucentTexture == null) 0 else 1
        )
        glUniform1ui(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_UseDynamic"), // TODO
            if (dynamicShadowMap == null || dynamic.isEmpty()) 0 else 1
        )

        glUniform3f(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_CameraPos"), // TODO
            (camera.intX - pos.x) + camera.fracX,
            (camera.intY - pos.y) + camera.fracY,
            (camera.intZ - pos.z) + camera.fracZ
        )

        GlStateManager._glBindVertexArray(EntityShadowBuffer.vertexArray)

        for ((texture, batches) in dynamic) {
            pass.bindTexture(
                "u_BlockTex",
                Minecraft.getInstance().textureManager.getTexture(texture).textureView,
                materialSampler
            )
            pass.bindTexture(
                "u_MaterialTex",
                Vibrancy.getOverlayTexture(texture, "material", false)?.textureView ?: Vibrancy.emptyTexture,
                materialSampler
            )

            if (!encoder.`vibrancy$trySetup`(backend, listOf())) {
                return false
            }

            batches.forEach { batch ->
                nglMultiDrawElementsBaseVertex(
                    GL_TRIANGLES,
                    batch.pElementCount,
                    GlIndexType.UNSIGNED_INT.formatId,
                    batch.pElementPointer,
                    batch.size,
                    batch.pBaseVertex
                )
            }
        }

        return true
    }
}