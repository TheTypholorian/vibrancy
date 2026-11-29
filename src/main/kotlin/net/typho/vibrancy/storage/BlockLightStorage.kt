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
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.caffeinemc.mods.sodium.client.render.viewport.ViewportProvider
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.typho.vibrancy.SkyLight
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

    fun onSectionChanged(section: RenderSection) {
        val chunk = Minecraft.getInstance().level!!.getChunk(section.position.x, section.position.z)
        val chunkSection = chunk.getSection(chunk.getSectionIndexFromSectionY(section.position.y))

        if (chunkSection.maybeHas { it.isRaytracedLight() }) {
            val lightSection = getSection(section.position)

            // might've added, removed, or not changed lights, so check them all
            val lights = mutableSetOf<Pair<BlockPos, BlockState>>()

            repeat(16) { x ->
                repeat(16) { y ->
                    repeat(16) { z ->
                        val state = chunkSection.getBlockState(x, y, z)

                        if (state.isRaytracedLight()) {
                            lights.add(BlockPos(x + section.position.minBlockX(), y + section.position.minBlockY(), z + section.position.minBlockZ()) to state)
                        }
                    }
                }
            }

            val old = lightSection.lights.toMutableMap()
            lightSection.lights.clear()

            for ((pos, state) in lights) {
                lightSection.lights[pos] = old.remove(pos)?.let { if (it.state != state) null else it } ?: BlockLight(pos, state)
            }

            old.forEach { (pos, light) -> light.close() }
        } else {
            getSection(section.position).close()
        }

        for (x in (section.position.x - 1).coerceAtLeast(region.chunkX)..(section.position.x + 1).coerceAtMost(region.chunkX + RenderRegion.REGION_WIDTH - 1)) {
            for (y in (section.position.y - 1).coerceAtLeast(region.chunkY)..(section.position.y + 1).coerceAtMost(region.chunkY + RenderRegion.REGION_HEIGHT - 1)) {
                for (z in (section.position.z - 1).coerceAtLeast(region.chunkZ)..(section.position.z + 1).coerceAtMost(region.chunkZ + RenderRegion.REGION_LENGTH - 1)) {
                    val targetPos = SectionPos.of(x, y, z)
                    val section = getSection(targetPos)

                    for (light in section.lights.values) {
                        light.collectDirty = true
                        light.generateDirty = true
                    }
                }
            }
        }
    }

    fun getSection(pos: SectionPos) = sections[LocalSectionIndex.pack(pos.x, pos.y, pos.z)]

    override fun close() {
        sections.forEach { it.close() }
    }

    fun render(camera: CameraTransform, target: RenderTarget, viewport: Viewport, sectionManager: RenderSectionManager) {
        lightsRendered = 0
        lightsCollected = 0
        lightsUpdated = 0

        sections.forEach { section ->
            section.lights.values.forEach { light ->
                if (light.collectDirty) {
                    if (light.collect()) {
                        //light.collectDirty = false
                        lightsCollected++
                    }
                }

                if (light.generateDirty || (light.animatedTextures.isNotEmpty() && Vector3i.distanceSquared(camera.intX, camera.intY, camera.intZ, light.pos.x, light.pos.y, light.pos.z) < (32 * 32))) {
                    light.generateShadowMap()
                    //light.generateDirty = false
                    lightsUpdated++
                }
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

    class Section : AutoCloseable {
        @JvmField
        val lights = mutableMapOf<BlockPos, BlockLight>()

        override fun close() {
            lights.values.forEach { it.close() }
            lights.clear()
        }
    }
}