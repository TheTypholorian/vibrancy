package net.typho.vibrancy.storage

import com.mojang.blaze3d.opengl.GlRenderPass
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import com.mojang.blaze3d.vertex.PoseStack
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.ShapeRenderer
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.shapes.Shapes
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.mixin.render.GlCommandEncoderAccessor
import net.typho.vibrancy.mixin.render.GlRenderPassAccessor
import net.typho.vibrancy.mixin.render.RenderPassAccessor
import org.joml.Vector3i
import java.util.*

class BlockLightStorage(
    @JvmField
    val region: RenderRegion
) : AutoCloseable {
    companion object {
        @JvmStatic
        fun BlockState.isRaytracedLight() = lightEmission >= 8 && !`is`(Blocks.LAVA) && !`is`(Blocks.CAVE_VINES) && !`is`(Blocks.CAVE_VINES_PLANT) && !`is`(Blocks.FIRE) && !`is`(Blocks.SOUL_FIRE) && !`is`(Blocks.GLOWSTONE) // TODO

        @JvmStatic
        fun BlockState.isSubtleLight() = lightEmission > 0 && !isRaytracedLight()
    }

    @JvmField
    val lights = mutableMapOf<BlockPos, BlockLight>()
    @JvmField
    val subtleLights = mutableMapOf<SectionPos, SubtleLightSection>()
    @JvmField
    var lightsRendered = 0
    @JvmField
    var lightsCollected = 0
    @JvmField
    var lightsUpdated = 0

    @JvmField
    var subtleLightsRendered = 0
    @JvmField
    var subtleLightsCollected = 0
    @JvmField
    var subtleLightsUpdated = 0

    override fun close() {
        lights.values.forEach { it.close() }
        lights.clear()
        subtleLights.values.forEach { it.close() }
        subtleLights.clear()
    }

    fun clearAllCachedBatches() {
        lights.forEach { (pos, light) ->
            light.collectDirty = true
        }
        subtleLights.forEach { (pos, section) ->
            section.collectDirty = true
        }
    }

    fun clearCachedBatchFor(pass: TerrainRenderPass) {
        clearAllCachedBatches() // TODO
    }

    fun onSectionChanged(section: RenderSection) {
        if (isSectionInBounds(section.chunkX, section.chunkY, section.chunkZ)) {
            val old = mutableMapOf<BlockPos, BlockLight>()

            lights.values.removeIf { light ->
                if (light.pos.x shr 4 == section.chunkX && light.pos.y shr 4 == section.chunkY && light.pos.z shr 4 == section.chunkZ) {
                    old[light.pos] = light
                    true
                } else {
                    false
                }
            }

            val chunk = Minecraft.getInstance().level!!.getChunk(section.chunkX, section.chunkZ)

            @Suppress("SENSELESS_COMPARISON")
            if (chunk != null) {
                val yIndex = chunk.getSectionIndexFromSectionY(section.chunkY)

                if (yIndex in chunk.sections.indices) {
                    val chunkSection = chunk.getSection(yIndex)

                    if (chunkSection != null) {
                        // might've added, removed, or not changed lights, so check them all
                        val lights = mutableSetOf<Pair<BlockPos, BlockState>>()

                        if (chunkSection.maybeHas { it.isRaytracedLight() }) {
                            repeat(16) { x ->
                                repeat(16) { y ->
                                    repeat(16) { z ->
                                        val state = chunkSection.getBlockState(x, y, z)

                                        if (state.isRaytracedLight()) {
                                            lights.add(BlockPos(x + section.originX, y + section.originY, z + section.originZ) to state)
                                        }
                                    }
                                }
                            }
                        }

                        for ((pos, state) in lights) {
                            val oldLight = old[pos]

                            this.lights[pos] = if (oldLight?.state == state) {
                                old.remove(pos)
                                oldLight
                            } else BlockLight(pos, state)
                        }

                        // TODO neighbors
                        if (chunkSection.maybeHas { it.isSubtleLight() }) {
                            val light = subtleLights[section.position]

                            if (light != null) {
                                if (light.section !== section) {
                                    light.section = section
                                }
                            } else {
                                subtleLights[section.position] = SubtleLightSection(section)
                            }
                        }
                    }
                }
            }

            old.forEach { (pos, light) -> light.close() }
        }

        val rangeX = (section.originX - BlockLight.LIGHT_RADIUS)..(section.originX + 16 + BlockLight.LIGHT_RADIUS)
        val rangeY = (section.originY - BlockLight.LIGHT_RADIUS)..(section.originY + 16 + BlockLight.LIGHT_RADIUS)
        val rangeZ = (section.originZ - BlockLight.LIGHT_RADIUS)..(section.originZ + 16 + BlockLight.LIGHT_RADIUS)

        lights.values.forEach { light ->
            if (light.pos.x in rangeX && light.pos.y in rangeY && light.pos.z in rangeZ) {
                light.collectDirty = true
                light.updateDirty = true
            }
        }

        /*
        for (x in rangeX) {
            for (y in rangeY) {
                for (z in rangeZ) {
                    subtleLights[SectionPos.of(x, y, z)]?.let {
                        it.collectDirty = true
                        it.updateDirty = true
                    }
                }
            }
        }
         */
    }

    fun isSectionInBounds(x: Int, y: Int, z: Int) = x in (region.chunkX until region.chunkX + RenderRegion.REGION_WIDTH) && y in (region.chunkY until region.chunkY + RenderRegion.REGION_HEIGHT) && z in (region.chunkZ until region.chunkZ + RenderRegion.REGION_LENGTH)

    fun render(camera: CameraTransform, target: RenderTarget, viewport: Viewport) {
        lightsRendered = 0
        lightsCollected = 0
        lightsUpdated = 0

        for (light in lights.values) {
            if (Vector3i.distanceSquared(camera.intX, camera.intY, camera.intZ, light.pos.x, light.pos.y, light.pos.z) < (32 * 32)) {
                if (light.animatedTextures.isNotEmpty()) {
                    light.updateShadowMap()
                    lightsUpdated++

                    if (light.updateDirty) {
                        light.updateDirty = false
                        light.numUpdates++
                    }
                }

                light.updateDynamicShadowMap(camera)
            }
        }

        for (light in lights.values) {
            if (light.collectDirty) {
                light.collect()
                light.collectDirty = false
                light.numCollects++
                lightsCollected++
                break
            }

            if (light.updateDirty) {
                light.updateShadowMap()
                lightsUpdated++
                light.updateDirty = false
                light.numUpdates++
                break
            }
        }

        subtleLightsRendered = 0
        subtleLightsCollected = 0
        subtleLightsUpdated = 0

        subtleLights.values.forEach { section ->
            if (section.collectDirty) {
                section.collect()
                section.collectDirty = false
                section.numCollects++
                subtleLightsCollected++
            }

            if (section.updateDirty) {
                section.update()
                section.updateDirty = false
                section.numUpdates++
                subtleLightsUpdated++
            }
        }

        if (lights.isNotEmpty()) {
            RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                { "Render point lights" },
                target.colorTextureView!!,
                OptionalInt.empty(),
                target.depthTextureView!!,
                OptionalDouble.empty()
            ).use { pass ->
                pass.setPipeline(Vibrancy.pointLightRenderPipeline)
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
                pass.bindTexture(
                    "u_MaterialTex",
                    Minecraft.getInstance().textureManager.getTexture(Vibrancy.materialAtlasLocation).textureView,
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
                lights.values.forEach {
                    if (it.render(pass, camera, viewport)) {
                        lightsRendered++
                    }
                }
            }

            if (Minecraft.getInstance().debugEntries.isCurrentlyEnabled(Vibrancy.debugInfo)) {
                val buffers = Minecraft.getInstance().renderBuffers().bufferSource()
                val buffer = buffers.getBuffer(Vibrancy.debugLinesRenderType)
                val stack = PoseStack()

                lights.values.forEach {
                    if (!it.isCulled(viewport)) {
                        ShapeRenderer.renderShape(
                            stack,
                            buffer,
                            Shapes.block(),
                            it.pos.x - camera.x,
                            it.pos.y - camera.y,
                            it.pos.z - camera.z,
                            if (it.isCulled(viewport)) 0xFFFF0000.toInt() else 0xFF00FF00.toInt(),
                            5f
                        )
                    }
                }

                buffers.endLastBatch()
            }
        }

        if (subtleLights.isNotEmpty()) {
            RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                { "Render subtle lights" },
                target.colorTextureView!!,
                OptionalInt.empty(),
                target.depthTextureView!!,
                OptionalDouble.empty()
            ).use { pass ->
                pass.setPipeline(Vibrancy.subtleLightRenderPipeline)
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

                pass as RenderPassAccessor
                val backend = pass.`vibrancy$backend`()
                backend as GlRenderPass
                backend as GlRenderPassAccessor
                val encoder = backend.`vibrancy$encoder`()
                encoder as GlCommandEncoderAccessor

                if (encoder.`vibrancy$trySetup`(backend, listOf())) {
                    subtleLights.values.forEach {
                        if (it.render(pass, camera, viewport)) {
                            subtleLightsRendered++
                        }
                    }
                }
            }
        }
    }

    fun collectDynamic() {
        lights.values.forEach {
            it.collectDynamic()
        }
    }

    fun renderDynamic(camera: CameraTransform, target: RenderTarget) {
        if (lights.isNotEmpty()) {
            RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                { "Render point lights on entities" },
                target.colorTextureView!!,
                OptionalInt.empty(),
                target.depthTextureView!!,
                OptionalDouble.empty()
            ).use { pass ->
                pass.setPipeline(Vibrancy.pointLightDynamicRenderPipeline)
                pass.setUniform(
                    "u_Globals",
                    (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor)
                        .`vibrancy$uniformBufferManager`()
                        .uniformBuffer
                )
                lights.values.forEach {
                    it.renderDynamic(pass, camera)
                }
            }
        }
    }
}