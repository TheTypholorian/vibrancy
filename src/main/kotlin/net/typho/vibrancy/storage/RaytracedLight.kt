package net.typho.vibrancy.storage

import com.mojang.blaze3d.opengl.*
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import net.caffeinemc.mods.sodium.api.texture.SpriteUtil
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlIndexType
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
import net.typho.vibrancy.BlockLightType
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.Vibrancy.isVisible
import net.typho.vibrancy.ext.SpriteContentsExt
import net.typho.vibrancy.mixin.collection.DefaultChunkRendererAccessor
import net.typho.vibrancy.mixin.collection.RenderRegionAccessor
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.mixin.render.GlCommandEncoderAccessor
import net.typho.vibrancy.mixin.render.GlRenderPassAccessor
import net.typho.vibrancy.mixin.render.GlVertexArrayTessellationAccessor
import net.typho.vibrancy.mixin.render.RenderPassAccessor
import net.typho.vibrancy.storage.EntityShadowBuffer.condense
import net.typho.vibrancy.util.ShadowMap
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL20.*
import org.lwjgl.opengl.GL30.glUniform1ui
import org.lwjgl.opengl.GL32.nglMultiDrawElementsBaseVertex
import org.lwjgl.opengl.GL33.glBindSampler
import java.nio.BufferOverflowException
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
    val shadowMap = ShadowMap(TEXTURE_SIZE * 6, TEXTURE_SIZE, "Raytraced light shadow map at $pos")
    var dynamicShadowMap: RenderTarget? = null
        private set
    @JvmField
    val batches = mutableMapOf<RenderRegion, BatchGroup>()
    var animatedTextures: Collection<TextureAtlasSprite> = listOf()
        protected set
    var sections: Map<RenderRegion, List<RenderSection>> = mapOf()
        protected set
    var dynamic: List<EntityShadowBuffer.RenderInfo> = listOf()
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

    init {
        count++
    }

    override fun close() {
        count--
        shadowMap.close()
        dynamicShadowMap?.destroyBuffers()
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

    fun bindUniforms(encoder: GlCommandEncoderAccessor) {
        glUniform3f(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_LightColor"), // TODO
            info.color.x(),
            info.color.y(),
            info.color.z(),
        )
        glUniform1f(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_LightRadius"), // TODO
            info.radius
        )
        glUniform3f(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_LightOffset"), // TODO
            info.offset.x(),
            info.offset.y(),
            info.offset.z(),
        )
    }

    fun isCulled(viewport: Viewport): Boolean {
        return !sections.any { (region, sections) -> sections.any { it.isVisible(viewport) } }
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

        updateDirty = true
    }

    fun updateShadowMap(pipeline: RenderPipeline, texture: RenderTarget, name: String, draw: (RenderPass, GlRenderPass, GlCommandEncoderAccessor) -> Unit): Boolean {
        RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            { "Update $name shadow map at $pos" },
            texture.colorTextureView!!,
            OptionalInt.of(0),
            texture.depthTextureView!!,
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

    fun updateDynamicShadowMap(camera: CameraTransform) {
        if (dynamic.isNotEmpty()) {
            val dynamicShadowMap = dynamicShadowMap ?: TextureTarget("Dynamic raytraced light shadow map at $pos", TEXTURE_SIZE * 6, TEXTURE_SIZE, true).also { dynamicShadowMap = it }
            val materialSampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE,
                AddressMode.CLAMP_TO_EDGE,
                FilterMode.NEAREST,
                FilterMode.NEAREST,
                true
            )

            val dynamic = dynamic.condense().mapKeys { (texture, batches) -> Minecraft.getInstance().textureManager.getTexture(texture).textureView }

            updateShadowMap(Vibrancy.raytracedLightDynamicShadowMapPipeline, dynamicShadowMap, "dynamic solid") { pass, backend, encoder ->
                glUniform3f(
                    glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_CameraPos"), // TODO
                    (camera.intX - pos.x) + camera.fracX,
                    (camera.intY - pos.y) + camera.fracY,
                    (camera.intZ - pos.z) + camera.fracZ
                )
                bindUniforms(encoder)

                GlStateManager._glBindVertexArray(EntityShadowBuffer.vertexArray)
                val faceLocation = glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_Face") // TODO

                val blockTexUniform = (backend as GlRenderPassAccessor).`vibrancy$pipeline`().program.uniforms["u_BlockTex"] as Uniform.Sampler

                GlStateManager._glUniform1i(blockTexUniform.location, blockTexUniform.samplerIndex)
                GlStateManager._activeTexture(GL_TEXTURE0 + blockTexUniform.samplerIndex)
                glBindSampler(blockTexUniform.samplerIndex, (materialSampler as GlSampler).id)

                for ((texture, batches) in dynamic) {
                    GlStateManager._bindTexture((texture.texture() as GlTexture).glId())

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
                            Vibrancy.drawCallsThisFrame++
                        }
                    }
                }
            }
        }
    }

    fun updateShadowMap() {
        if (batches.isNotEmpty()) {
            if (batches.any { it.value.solid != null }) {
                updateShadowMap(Vibrancy.raytracedLightShadowMapPipeline, shadowMap.solid, "solid") { pass, backend, encoder ->
                    for ((region, group) in batches) {
                        val batch = group.solid ?: continue
                        val resources = region.resources ?: continue
                        val tessellation = resources.tessellation ?: continue
                        tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?

                        glUniform3i(
                            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_RegionOffset"), // TODO
                            region.originX - pos.x,
                            region.originY - pos.y,
                            region.originZ - pos.z
                        )
                        bindUniforms(encoder)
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
                            Vibrancy.drawCallsThisFrame++
                        }
                    }
                }
            }

            if (batches.any { it.value.translucent != null }) {
                updateShadowMap(Vibrancy.raytracedLightShadowMapPipeline, shadowMap.translucentOrNew(), "translucent") { pass, backend, encoder ->
                    for ((region, group) in batches) {
                        val batch = group.translucent ?: continue
                        val resources = region.resources ?: continue
                        val tessellation = resources.indexedTessellation ?: continue
                        tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?

                        glUniform3i(
                            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_RegionOffset"), // TODO
                            region.originX - pos.x,
                            region.originY - pos.y,
                            region.originZ - pos.z
                        )
                        bindUniforms(encoder)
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
                            Vibrancy.drawCallsThisFrame++
                        }
                    }
                }
            }
        }
    }

    fun render(pass: RenderPass, camera: CameraTransform, viewport: Viewport): Boolean {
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
        val translucent = shadowMap.translucent ?: ShadowMap.emptyBlockMap
        pass.bindTexture("u_TranslucentColorTex", translucent.colorTextureView!!, shadowSampler)
        pass.bindTexture("u_TranslucentDepthTex", translucent.depthTextureView!!, shadowSampler)
        pass.bindTexture("u_DynamicShadowTex", (dynamicShadowMap ?: ShadowMap.emptyBlockMap).depthTextureView!!, shadowSampler)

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
        bindUniforms(encoder)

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
                glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_RegionOffset"), // TODO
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
            Vibrancy.drawCallsThisFrame++
        }

        return true
    }

    fun collectDynamic(viewport: Viewport) {
        val level = Minecraft.getInstance().level ?: return
        val entities = level.getEntities(null, AABB.ofSize(pos.center, info.radius * 2.0, info.radius * 2.0, info.radius * 2.0))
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

    fun renderDynamic(pass: RenderPass, camera: CameraTransform): Boolean {
        // TODO culling

        val dynamic = dynamic.filter { it.isVisible }.condense()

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

        pass.bindTexture("u_ShadowTex", shadowMap.solid.depthTextureView!!, shadowSampler)
        val translucent = shadowMap.translucent ?: ShadowMap.emptyBlockMap
        pass.bindTexture("u_TranslucentColorTex", translucent.colorTextureView!!, shadowSampler)
        pass.bindTexture("u_TranslucentDepthTex", translucent.depthTextureView!!, shadowSampler)
        pass.bindTexture("u_DynamicShadowTex", (dynamicShadowMap ?: ShadowMap.emptyBlockMap).depthTextureView!!, shadowSampler)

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
        bindUniforms(encoder)

        GlStateManager._glBindVertexArray(EntityShadowBuffer.vertexArray)

        val blockTexUniform = (backend as GlRenderPassAccessor).`vibrancy$pipeline`().program.uniforms["u_BlockTex"] as Uniform.Sampler

        GlStateManager._glUniform1i(blockTexUniform.location, blockTexUniform.samplerIndex)
        GlStateManager._activeTexture(GL_TEXTURE0 + blockTexUniform.samplerIndex)
        glBindSampler(blockTexUniform.samplerIndex, (materialSampler as GlSampler).id)

        val materialTexUniform = (backend as GlRenderPassAccessor).`vibrancy$pipeline`().program.uniforms["u_MaterialTex"] as Uniform.Sampler

        GlStateManager._glUniform1i(materialTexUniform.location, materialTexUniform.samplerIndex)
        GlStateManager._activeTexture(GL_TEXTURE0 + materialTexUniform.samplerIndex)
        glBindSampler(materialTexUniform.samplerIndex, materialSampler.id)

        for ((texture, batches) in dynamic) {
            GlStateManager._activeTexture(GL_TEXTURE0 + blockTexUniform.samplerIndex)
            GlStateManager._bindTexture((Minecraft.getInstance().textureManager.getTexture(texture).texture as GlTexture).glId())

            GlStateManager._activeTexture(GL_TEXTURE0 + materialTexUniform.samplerIndex)
            GlStateManager._bindTexture(Vibrancy.getOverlayTexture(texture, "material", false)?.let { (it.texture as GlTexture).glId() } ?: 0)

            batches.forEach { batch ->
                nglMultiDrawElementsBaseVertex(
                    GL_TRIANGLES,
                    batch.pElementCount,
                    GlIndexType.UNSIGNED_INT.formatId,
                    batch.pElementPointer,
                    batch.size,
                    batch.pBaseVertex
                )
                Vibrancy.drawCallsThisFrame++
            }
        }

        return true
    }
}