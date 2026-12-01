package net.typho.vibrancy.storage

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import org.joml.Vector3i
import java.util.OptionalDouble
import java.util.OptionalInt
import kotlin.use

class BlockLightStorage(
    @JvmField
    val region: RenderRegion
) : AutoCloseable {
    companion object {
        @JvmStatic
        fun BlockState.isRaytracedLight() = lightEmission >= 8 && !`is`(Blocks.LAVA) && !`is`(Blocks.CAVE_VINES) && !`is`(Blocks.CAVE_VINES_PLANT) // TODO
    }

    @JvmField
    val sections = Array(RenderRegion.REGION_SIZE) { Section() }
    @JvmField
    var lightsRendered = 0
    @JvmField
    var lightsCollected = 0
    @JvmField
    var lightsUpdated = 0

    override fun close() {
        sections.forEach { it.clear() }
    }

    fun clearAllCachedBatches() {
        sections.forEach { it.lights.forEach { (pos, light) ->
            light.collectDirty = light.collectDirty or BlockLight.COLLECT_DIRTY_TO_BATCH_CLEAR
        } }
    }

    fun clearCachedBatchFor(pass: TerrainRenderPass) {
        clearAllCachedBatches() // TODO
    }

    fun onSectionChanged(section: RenderSection) {
        val lightSection = getSection(section.chunkX, section.chunkY, section.chunkZ)

        if (lightSection != null) {
            val old = lightSection.lights.toMutableMap()
            lightSection.lights.clear()

            val chunk = Minecraft.getInstance().level!!.getChunk(section.chunkX, section.chunkZ)

            @Suppress("SENSELESS_COMPARISON")
            if (chunk != null) {
                val chunkSection = chunk.getSection(chunk.getSectionIndexFromSectionY(section.chunkY))

                if (chunkSection != null) {
                    // might've added, removed, or not changed lights, so check them all
                    val lights = mutableSetOf<Pair<BlockPos, BlockState>>()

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

                    for ((pos, state) in lights) {
                        lightSection.lights[pos] = old.remove(pos)?.let { if (it.state != state) null else it } ?: BlockLight(pos, state)
                    }
                }
            }

            old.forEach { (pos, light) -> light.close() }
        }

        for (x in (section.chunkX - 1)..(section.chunkX + 1)) {
            for (y in (section.chunkY - 1)..(section.chunkY + 1)) {
                for (z in (section.chunkZ - 1)..(section.chunkZ + 1)) {
                    val section = getSection(x, y, z) ?: continue

                    for (light in section.lights.values) {
                        light.collectDirty = light.collectDirty or BlockLight.COLLECT_DIRTY_TO_SECTION_CHANGE
                        light.generateDirty = true
                    }
                }
            }
        }
    }

    fun isInBounds(x: Int, y: Int, z: Int) = x in (region.chunkX until region.chunkX + RenderRegion.REGION_WIDTH) && y in (region.chunkY until region.chunkY + RenderRegion.REGION_HEIGHT) && z in (region.chunkZ until region.chunkZ + RenderRegion.REGION_LENGTH)

    fun getSection(x: Int, y: Int, z: Int): Section? {
        if (!isInBounds(x, y, z)) {
            return null
        }

        return sections[LocalSectionIndex.pack(x, y, z)]
    }

    fun render(camera: CameraTransform, target: RenderTarget, viewport: Viewport, sectionManager: RenderSectionManager) {
        lightsRendered = 0
        lightsCollected = 0
        lightsUpdated = 0

        sections.forEach { section ->
            section.lights.values.forEach { light ->
                if (light.collectDirty != 0) {
                    light.collect()

                    if ((light.collectDirty and BlockLight.COLLECT_DIRTY_TO_BATCH_CLEAR) != 0) {
                        light.numCollectsToBatchClear++
                    }

                    if ((light.collectDirty and BlockLight.COLLECT_DIRTY_TO_SECTION_CHANGE) != 0) {
                        light.numCollectsToSectionChange++
                    }

                    light.collectDirty = 0
                    lightsCollected++
                }

                if (light.animatedTextures.isNotEmpty() && Vector3i.distanceSquared(camera.intX, camera.intY, camera.intZ, light.pos.x, light.pos.y, light.pos.z) < (32 * 32)) {
                    light.generateShadowMap()
                    lightsUpdated++

                    if (light.generateDirty) {
                        light.generateDirty = false
                        light.numGenerates++
                    }
                } else if (light.generateDirty) {
                    light.generateShadowMap()
                    light.generateDirty = false
                    light.numGenerates++
                    lightsUpdated++
                }

                light.generateDynamicShadowMap(camera)
            }
        }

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
            pass.setUniform(
                "u_Globals",
                (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor)
                    .`vibrancy$uniformBufferManager`()
                    .uniformBuffer
            )
            sections.forEach {
                it.lights.values.forEach {
                    if (it.render(pass, camera, viewport, sectionManager)) {
                        lightsRendered++
                    }
                }
            }
        }
    }

    fun collectDynamic() {
        sections.forEach {
            it.lights.values.forEach {
                it.collectDynamic()
            }
        }
    }

    fun renderDynamic(camera: CameraTransform, target: RenderTarget) {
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
            sections.forEach {
                it.lights.values.forEach {
                    if (it.renderDynamic(pass, camera)) {
                    }
                }
            }
        }
    }

    class Section {
        @JvmField
        val lights = mutableMapOf<BlockPos, BlockLight>()

        fun clear() {
            lights.values.forEach { it.close() }
            lights.clear()
        }
    }
}