package net.typho.vibrancy.storage

import com.mojang.blaze3d.PrimitiveTopology
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion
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
import net.typho.vibrancy.ext.DrawContextExt
import net.typho.vibrancy.mixin.collection.RenderRegionAccessor
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.storage.EntityBuffer.maxElementCount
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
    var dynamicShadowMaps = 0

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

    fun recollectAll() {
        raytracedLights.forEach { [pos, light] ->
            light.collectDirty = true
        }
        subtleLights.forEach { [pos, section] ->
            section.collectDirty = true
        }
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

            val level = Minecraft.getInstance().level!!
            val chunk = level.getChunk(section.chunkX, section.chunkZ)

            @Suppress("SENSELESS_COMPARISON")
            if (chunk != null) {
                val yIndex = level.getSectionIndexFromSectionY(section.chunkY)

                if (yIndex >= 0 && yIndex <= chunk.highestFilledSectionIndex) {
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
                            } else BlockLightType.Raytraced.registry[state]!!.second(level, pos, state)
                        }

                        if (chunkSection.maybeHas { BlockLightType.Subtle.registry.containsKey(it) }) {
                            val light = subtleLights[section.position]

                            if (light != null) {
                                if (light.renderSection !== section) {
                                    light.renderSection = section
                                }
                            } else {
                                subtleLights[section.position] = SubtleLightSection.create(section)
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

        for (x in (section.chunkX - 1).coerceAtLeast(region.chunkX)..(section.chunkX + 1).coerceAtMost(region.chunkX + RenderRegion.REGION_WIDTH - 1)) {
            for (y in (section.chunkY - 1).coerceAtLeast(region.chunkY)..(section.chunkY + 1).coerceAtMost(region.chunkY + RenderRegion.REGION_HEIGHT - 1)) {
                for (z in (section.chunkZ - 1).coerceAtLeast(region.chunkZ)..(section.chunkZ + 1).coerceAtMost(region.chunkZ + RenderRegion.REGION_LENGTH - 1)) {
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
        context as DrawContextExt

        lightsRendered = 0
        lightsCollected = 0
        lightsUpdated = 0
        dynamicShadowMaps = 0

        var anyRaytracedDirty = false

        for (light in raytracedLights.values) {
            if (light.isEnabled()) {
                if (light.collectDirty) {
                    light.collect()
                    light.collectDirty = false
                    light.numCollects++
                    lightsCollected++
                }

                anyRaytracedDirty = anyRaytracedDirty or light.updateDirty
            }
        }

        for (light in raytracedLights.values) {
            if (light.isEnabled()) {
                if (Vector3i.distanceSquared(camera.intX, camera.intY, camera.intZ, light.pos.x, light.pos.y, light.pos.z) < 32 * 32 /* TODO */) {
                    if (light.isShadowMapPersistentlyDirty()) {
                        light.updateShadowMap(context)
                        lightsUpdated++

                        if (light.updateDirty) {
                            light.updateDirty = false
                            light.numUpdates++
                        }
                    }

                    if (light.updateDynamicShadowMap(camera, context)) {
                        dynamicShadowMaps++
                    }
                }
            }
        }

        if (anyRaytracedDirty) {
            val cameraPos = BlockPos(camera.intX, camera.intY, camera.intZ)
            val light = raytracedLights.filterValues { it.updateDirty }.entries.minByOrNull { entry -> entry.key.distSqr(cameraPos) }

            if (light != null) {
                light.value.updateShadowMap(context)
                light.value.updateDirty = false
                light.value.numUpdates++
                lightsUpdated++
            }
        }

        subtleLightsRendered = 0
        subtleLightsCollected = 0
        subtleLightsUpdated = 0

        var anySubtleDirty = false

        subtleLights.values.removeIf {
            if (!it.updateDirty && !it.hasLight) {
                it.close()
                true
            } else {
                false
            }
        }

        val sectionManager = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`()

        for ([pos, section] in subtleLights) {
            if (section.renderSection == null) {
                val region = sectionManager.regions.getForChunk(pos.x, pos.y, pos.z) ?: continue
                section.renderSection = (region as RenderRegionAccessor).`vibrancy$sections`()[LocalSectionIndex.pack(pos.x, pos.y, pos.z)] ?: continue
            }

            if (section.collectDirty && section.collect()) {
                section.collectDirty = false
                section.numCollects++
                subtleLightsCollected++
            }

            anySubtleDirty = anySubtleDirty or section.updateDirty
        }

        if (anySubtleDirty) {
            val cameraSection = SectionPos.of(SectionPos.blockToSectionCoord(camera.intX), SectionPos.blockToSectionCoord(camera.intY), SectionPos.blockToSectionCoord(camera.intZ))
            val sections = subtleLights.filterValues { it.updateDirty }.entries.sortedBy { entry -> entry.key.distSqr(cameraSection) }

            for ([pos, section] in sections) {
                if (section.update(this)) {
                    section.updateDirty = false
                    section.numUpdates++
                    subtleLightsUpdated++

                    break // reduce lag by only updating at most one per region per frame
                }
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
            val sequentialBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
            val indexBuffer = sequentialBuffer.getBuffer(raytracedLights.values.maxOf { it.batches.values.maxOfOrNull { (if (translucent) it.translucent else it.solid)?.maxElementCount ?: 0 } ?: 0 })

            if (raytracedLights.values.any { it.dynamic.isNotEmpty() }) {
                RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    { "Raytraced lights" },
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
                    pass.setIndexBuffer(indexBuffer, sequentialBuffer.type())

                    raytracedLights.values.forEach {
                        if (it.render(pass, camera, viewport, context, translucent, true)) {
                            lightsRendered++
                        }
                    }
                }
            }

            if (raytracedLights.values.any { it.dynamic.isEmpty() }) {
                RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    { "Raytraced lights (no dynamic)" },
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
                    pass.setIndexBuffer(indexBuffer, sequentialBuffer.type())

                    raytracedLights.values.forEach {
                        if (it.render(pass, camera, viewport, context, translucent, false)) {
                            lightsRendered++
                        }
                    }
                }
            }
        }

        if (subtleLights.isNotEmpty()) {
            val sequentialBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
            val indexBuffer = sequentialBuffer.getBuffer(subtleLights.values.maxOf { (if (translucent) it.translucentBatch else it.solidBatch).maxElementCount })
            val resources = region.resources

            if (resources != null) {
                RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    { "Subtle lights" },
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
                    pass.setVertexBuffer(0, resources.geometryBuffer.slice())
                    pass.setIndexBuffer(indexBuffer, sequentialBuffer.type())
                    context.`vibrancy$world`(
                        0,
                        (region.originX - camera.intX) - camera.fracX,
                        (region.originY - camera.intY) - camera.fracY,
                        (region.originZ - camera.intZ) - camera.fracZ
                    )

                    subtleLights.values.forEach {
                        if (it.render(pass, viewport, context, translucent)) {
                            subtleLightsRendered++
                        }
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

    fun renderDynamic(camera: CameraTransform, target: RenderTarget, viewport: Viewport, context: DrawContext) {
        if (raytracedLights.values.any { it.dynamic.isNotEmpty() }) {
            val sequentialBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
            val indexBuffer = sequentialBuffer.getBuffer(raytracedLights.values.maxOf { it.dynamic.maxElementCount })

            RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                { "Raytraced lights on entities" },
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
                pass.setIndexBuffer(indexBuffer, sequentialBuffer.type())

                raytracedLights.values.forEach {
                    it.renderDynamic(pass, camera, viewport, context)
                }
            }
        }
    }
}