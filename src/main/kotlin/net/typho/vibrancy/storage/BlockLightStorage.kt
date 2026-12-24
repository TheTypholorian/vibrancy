package net.typho.vibrancy.storage

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.world.level.block.state.BlockState
import net.typho.vibrancy.BlockLightType
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.VibrancyRenderPipelines
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import org.joml.Vector3i
import java.util.*

class BlockLightStorage(
    @JvmField
    val region: RenderRegion
) : AutoCloseable {
    @JvmField
    val raytracedLights = mutableMapOf<BlockPos, RaytracedLight>()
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
        raytracedLights.values.forEach { it.close() }
        raytracedLights.clear()
        subtleLights.values.forEach { it.close() }
        subtleLights.clear()
    }

    fun clearAllCachedBatches() {
        raytracedLights.forEach { [pos, light] ->
            light.collectDirty = true
        }
        subtleLights.forEach { [pos, section] ->
            section.collectDirty = true
        }
    }

    fun clearCachedBatchFor(pass: TerrainRenderPass) {
        clearAllCachedBatches() // TODO
    }

    fun onSectionChanged(section: RenderSection) {
        if (isSectionInBounds(section.chunkX, section.chunkY, section.chunkZ)) {
            val old = mutableMapOf<BlockPos, RaytracedLight>()

            raytracedLights.values.removeIf { light ->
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

                        if (chunkSection.maybeHas { BlockLightType.Raytraced.registry.containsKey(it) }) {
                            repeat(16) { x ->
                                repeat(16) { y ->
                                    repeat(16) { z ->
                                        val state = chunkSection.getBlockState(x, y, z)

                                        if (BlockLightType.Raytraced.registry.containsKey(state)) {
                                            lights.add(BlockPos(x + section.originX, y + section.originY, z + section.originZ) to state)
                                        }
                                    }
                                }
                            }
                        }

                        for ([pos, state] in lights) {
                            val oldLight = old[pos]

                            this.raytracedLights[pos] = if (oldLight?.state == state) {
                                old.remove(pos)
                                oldLight
                            } else RaytracedLight(pos, state)
                        }

                        // TODO neighbors
                        if (chunkSection.maybeHas { BlockLightType.Subtle.registry.containsKey(it) }) {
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

            old.forEach { [pos, light] -> light.close() }
        }

        val rangeX = (section.originX - RaytracedLight.MAX_LIGHT_RADIUS) until (section.originX + 16 + RaytracedLight.MAX_LIGHT_RADIUS)
        val rangeY = (section.originY - RaytracedLight.MAX_LIGHT_RADIUS) until (section.originY + 16 + RaytracedLight.MAX_LIGHT_RADIUS)
        val rangeZ = (section.originZ - RaytracedLight.MAX_LIGHT_RADIUS) until (section.originZ + 16 + RaytracedLight.MAX_LIGHT_RADIUS)

        raytracedLights.values.forEach { light ->
            if (light.pos.x in rangeX && light.pos.y in rangeY && light.pos.z in rangeZ) {
                light.collectDirty = true
                light.updateDirty = true
            }
        }

        val sectionRangeX = (section.chunkX - 1)..(section.chunkX + 1)
        val sectionRangeY = (section.chunkY - 1)..(section.chunkY + 1)
        val sectionRangeZ = (section.chunkZ - 1)..(section.chunkZ + 1)

        for (x in sectionRangeX) {
            for (y in sectionRangeY) {
                for (z in sectionRangeZ) {
                    subtleLights[SectionPos.of(x, y, z)]?.let {
                        it.collectDirty = true
                        it.updateDirty = true
                    }
                }
            }
        }
    }

    fun isSectionInBounds(x: Int, y: Int, z: Int) = x in (region.chunkX until region.chunkX + RenderRegion.REGION_WIDTH) && y in (region.chunkY until region.chunkY + RenderRegion.REGION_HEIGHT) && z in (region.chunkZ until region.chunkZ + RenderRegion.REGION_LENGTH)

    fun render(camera: CameraTransform, target: RenderTarget, viewport: Viewport, context: DrawContext, translucent: Boolean) {
        lightsRendered = 0
        lightsCollected = 0
        lightsUpdated = 0

        for (light in raytracedLights.values) {
            if (Vector3i.distanceSquared(camera.intX, camera.intY, camera.intZ, light.pos.x, light.pos.y, light.pos.z) < (32 * 32) /* TODO */) {
                if (light.animatedTextures.isNotEmpty()) {
                    light.updateShadowMap(context)
                    lightsUpdated++

                    if (light.updateDirty) {
                        light.updateDirty = false
                        light.numUpdates++
                    }
                }

                light.updateDynamicShadowMap(camera, context)
            }
        }

        for (light in raytracedLights.values) {
            if (light.collectDirty) {
                light.collect()
                light.collectDirty = false
                light.numCollects++
                lightsCollected++
            }

            if (light.updateDirty) {
                light.updateShadowMap(context)
                lightsUpdated++
                light.updateDirty = false
                light.numUpdates++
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

        if (raytracedLights.isNotEmpty()) {
            @Suppress("DEPRECATION")
            val blockTex = Minecraft.getInstance().textureManager.getTexture(TextureAtlas.LOCATION_BLOCKS).textureView
            val materialTex = Minecraft.getInstance().textureManager.getTexture(Vibrancy.materialAtlasLocation).textureView
            val sampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE,
                AddressMode.CLAMP_TO_EDGE,
                FilterMode.NEAREST,
                FilterMode.NEAREST,
                true
            )
            val globals = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor)
                .`vibrancy$uniformBufferManager`()
                .uniformBuffer

            if (raytracedLights.values.any { it.dynamic.isNotEmpty() }) {
                RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    { "Render raytraced lights" },
                    target.colorTextureView!!,
                    Optional.empty(),
                    target.depthTextureView!!,
                    OptionalDouble.empty()
                ).use { pass ->
                    pass.setPipeline(VibrancyRenderPipelines.raytracedLight)
                    context.setContext(pass, VibrancyRenderPipelines.raytracedLight)
                    pass.bindTexture("u_BlockTex", blockTex, sampler)
                    pass.bindTexture("u_MaterialTex", materialTex, sampler)
                    pass.setUniform("u_Globals", globals)

                    raytracedLights.values.forEach {
                        if (it.dynamic.isNotEmpty() && it.render(pass, camera, viewport, context, translucent)) {
                            lightsRendered++
                        }
                    }
                }
            }

            if (raytracedLights.values.any { it.dynamic.isEmpty() }) {
                RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    { "Render raytraced lights (no dynamic)" },
                    target.colorTextureView!!,
                    Optional.empty(),
                    target.depthTextureView!!,
                    OptionalDouble.empty()
                ).use { pass ->
                    pass.setPipeline(VibrancyRenderPipelines.raytracedLightNoDynamic)
                    context.setContext(pass, VibrancyRenderPipelines.raytracedLightNoDynamic)
                    pass.bindTexture("u_BlockTex", blockTex, sampler)
                    pass.bindTexture("u_MaterialTex", materialTex, sampler)
                    pass.setUniform("u_Globals", globals)

                    raytracedLights.values.forEach {
                        if (it.dynamic.isEmpty() && it.render(pass, camera, viewport, context, translucent)) {
                            lightsRendered++
                        }
                    }
                }
            }

            // TODO
            /*
            if (Minecraft.getInstance().debugEntries.isCurrentlyEnabled(Vibrancy.debugInfo)) {
                val buffers = Minecraft.getInstance().renderBuffers().bufferSource()
                val buffer = buffers.getBuffer(Vibrancy.debugLinesRenderType)
                val stack = PoseStack()

                raytracedLights.values.forEach {
                    ShapeRenderer.renderShape(
                        stack,
                        buffer,
                        Shapes.block(),
                        it.pos.x - camera.x,
                        it.pos.y - camera.y,
                        it.pos.z - camera.z,
                        if (it.isCulled(viewport)) {
                            if (it.shadowMap.translucent == null) {
                                0xFFFF0000.toInt()
                            } else {
                                0xFFFF00FF.toInt()
                            }
                        } else {
                            if (it.shadowMap.translucent == null) {
                                0xFF00FF00.toInt()
                            } else {
                                0xFF00FFFF.toInt()
                            }
                        },
                        5f
                    )
                }

                buffers.endLastBatch()
            }
             */
        }

        if (subtleLights.isNotEmpty()) {
            RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                { "Render subtle lights" },
                target.colorTextureView!!,
                Optional.empty(),
                target.depthTextureView!!,
                OptionalDouble.empty()
            ).use { pass ->
                pass.setPipeline(VibrancyRenderPipelines.subtleLight)
                context.setContext(pass, VibrancyRenderPipelines.subtleLight)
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

                subtleLights.values.forEach {
                    if (it.render(pass, camera, viewport, context, translucent)) {
                        subtleLightsRendered++
                    }
                }
            }
        }
    }

    fun collectDynamic(viewport: Viewport) {
        raytracedLights.values.forEach {
            it.collectDynamic(viewport)
        }
    }

    fun renderDynamic(camera: CameraTransform, target: RenderTarget, context: DrawContext) {
        if (raytracedLights.values.any { it.dynamic.isNotEmpty() }) {
            RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                { "Render raytraced lights on entities" },
                target.colorTextureView!!,
                Optional.empty(),
                target.depthTextureView!!,
                OptionalDouble.empty()
            ).use { pass ->
                pass.setPipeline(VibrancyRenderPipelines.raytracedLightDynamic)
                pass.setUniform(
                    "u_Globals",
                    (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor)
                        .`vibrancy$uniformBufferManager`()
                        .uniformBuffer
                )
                context.setContext(pass, VibrancyRenderPipelines.raytracedLightDynamic)

                raytracedLights.values.forEach {
                    it.renderDynamic(pass, camera, context)
                }
            }
        }
    }
}