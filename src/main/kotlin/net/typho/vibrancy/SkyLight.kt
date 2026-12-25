package net.typho.vibrancy

import com.mojang.blaze3d.PrimitiveTopology
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import com.mojang.blaze3d.textures.GpuTexture
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.util.ARGB
import net.minecraft.world.level.Level
import net.typho.vibrancy.ext.DrawContextExt
import net.typho.vibrancy.ext.RenderRegionExt
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.util.ShadowMap
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import java.util.*
import kotlin.math.PI
import kotlin.math.sin

object SkyLight : AutoCloseable {
    const val TEXTURE_SIZE = 4096

    @JvmField
    val shadowMap = ShadowMap.Flat( // TODO
        TEXTURE_SIZE,
        TEXTURE_SIZE,
        GpuTexture.USAGE_TEXTURE_BINDING or GpuTexture.USAGE_RENDER_ATTACHMENT,
        "Sky light shadow map"
    )

    const val NUM_SHADOW_MAPS = 1
    var isRendered = false
        private set
    var lightDirection = Vector3f(0f, 0f, 1f)
        private set
    var lightColor = Vector4f()
        private set
    @JvmField
    val skyMatrix = Matrix4f()

    override fun close() {
        shadowMap.close()
    }

    fun updateShadowMap(
        camera: CameraTransform,
        sectionManager: RenderSectionManager,
        skyMatrix: Matrix4f,
        target: RenderTarget,
        name: String,
        context: DrawContext,
        translucent: Boolean
    ) {
        context as DrawContextExt

        val regions = sectionManager.regions.loadedRegions

        if (regions.isEmpty()) {
            return
        }

        val sequentialBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
        val indexBuffer = sequentialBuffer.getBuffer(regions.maxOf { (it as RenderRegionExt).`vibrancy$getSkyLightShadowBatch`(translucent).maxElementCount })

        RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            { "Update sky light $name shadow map" },
            target.colorTextureView!!,
            Optional.of(Vector4f(0f)),
            target.depthTextureView!!,
            OptionalDouble.of(1.0)
        ).use { pass ->
            pass.setPipeline(VibrancyRenderPipelines.skyLightShadowMap)
            pass.bindTexture(
                "u_BlockTex",
                @Suppress("DEPRECATION")
                Minecraft.getInstance().textureManager.getTexture(Vibrancy.transmissionAtlasLocation).textureView,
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
            context.setContext(pass, VibrancyRenderPipelines.skyLightShadowMap)
            pass.setIndexBuffer(indexBuffer, sequentialBuffer.type())

            context.`vibrancy$skyMatrix`(
                0,
                skyMatrix
            )

            for (region in regions) {
                val resources = region.resources ?: continue
                val batch = (region as RenderRegionExt).`vibrancy$getSkyLightShadowBatch`(translucent)

                if (!batch.isEmpty) {
                    pass.setVertexBuffer(0, resources.geometryBuffer.slice())

                    context.`vibrancy$lightOffset`(
                        64,
                        (region.originX - camera.intX) - camera.fracX,
                        (region.originY - camera.intY) - camera.fracY,
                        (region.originZ - camera.intZ) - camera.fracZ
                    )

                    batch.draw(context)
                    Vibrancy.drawCallsThisFrame++
                }
            }
        }
    }

    fun preRender(camera: CameraTransform, context: DrawContext) {
        isRendered = false

        val level = Minecraft.getInstance().level ?: return

        if (level.dimension() === Level.NETHER) { // TODO
            return
        }

        skyMatrix.identity()
        val tickDelta = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(false)

        if (level.dimensionType().hasEndFlashes()) { // TODO sky light registry
            if (Minecraft.getInstance().options.hideLightningFlash().get()) {
                return
            }

            val state = level.endFlashState() ?: return

            skyMatrix.rotateX(Math.toRadians(state.xAngle.toDouble()).toFloat())
            skyMatrix.rotateY(Math.toRadians(state.yAngle.toDouble() + 180).toFloat())

            var intensity = state.getIntensity(tickDelta)

            if (Minecraft.getInstance().gui.hud.bossOverlay.shouldCreateWorldFog()) {
                intensity /= 3
            }

            val lightmapState = Minecraft.getInstance().gameRenderer.gameRenderState().lightmapRenderState
            lightColor = Vector4f(lightmapState.skyLightColor, 1.5f * intensity) // TODO
        } else {
            val skyRenderState = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.skyRenderState

            val sunAngle = Math.toRadians(90.0).toFloat() + skyRenderState.sunAngle

            val sunScale = sin(sunAngle)
            val changeMark = 0.15f
            // Positive for sun, negative for moon
            val blend = (sunScale / changeMark).coerceIn(-1f..1f)

            skyMatrix.rotateX(-(Math.toRadians(90.0).toFloat() + skyRenderState.sunAngle) % PI.toFloat())
            skyMatrix.rotateY(Math.toRadians(90.0).toFloat())

            val sunriseColor = ARGB.vector4fFromARGB32(skyRenderState.sunriseAndSunsetColor)
            val sunColor = Vector3f(1f, 0.85f, 0.55f) // TODO
                .add(sunriseColor.xyz(Vector3f()).mul(sunriseColor.w.coerceAtLeast(0f)))
            val moonColor = Vector3f(0.15f, 0.16f, 0.2f) // TODO

            lightColor = Vector4f(
                sunColor.mul(blend.coerceAtLeast(0f), Vector3f())
                    .add(moonColor.mul((-blend).coerceAtLeast(0f), Vector3f())),
                1f
            )
        }

        lightDirection = Vector4f(0f, 0f, -1f, 0f)
            .mul(skyMatrix.invert(Matrix4f())) // why do we have to invert the matrix? we'll probably never know
            .xyz(Vector3f())
        skyMatrix.scale(1f / 256) // TODO make scale customizable
        isRendered = true

        val sectionManager = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`()
        updateShadowMap(camera, sectionManager, skyMatrix, shadowMap.solid, "solid", context, false)
        updateShadowMap(camera, sectionManager, skyMatrix, shadowMap.translucentOrNew(), "translucent", context, true)
    }

    fun render(camera: CameraTransform, target: RenderTarget, context: DrawContext, translucent: Boolean) {
        context as DrawContextExt

        val sectionManager = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`()
        val renderLists = sectionManager.renderLists

        if (!renderLists.iterator().hasNext()) {
            return
        }

        var visMask = ModelQuadFacing.UNASSIGNED.ordinal
        visMask = visMask or (if (lightDirection.x > 0) ModelQuadFacing.POS_X else ModelQuadFacing.NEG_X).ordinal
        visMask = visMask or (if (lightDirection.y > 0) ModelQuadFacing.POS_Y else ModelQuadFacing.NEG_Y).ordinal
        visMask = visMask or (if (lightDirection.z > 0) ModelQuadFacing.POS_Z else ModelQuadFacing.NEG_Z).ordinal

        val sequentialBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)
        val indexBuffer = sequentialBuffer.getBuffer(renderLists.iterator().asSequence().maxOf { (it.region as RenderRegionExt).`vibrancy$getSkyLightBatch`(translucent, visMask, it).maxElementCount })

        RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            { "Sky light" },
            target.colorTextureView!!,
            Optional.empty(),
            target.depthTextureView!!,
            OptionalDouble.empty()
        ).use { pass ->
            pass.setPipeline(VibrancyRenderPipelines.skyLight)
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
            pass.setIndexBuffer(indexBuffer, sequentialBuffer.type())
            context.setContext(pass, VibrancyRenderPipelines.skyLight)

            val shadowSampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE,
                AddressMode.CLAMP_TO_EDGE,
                FilterMode.LINEAR,
                FilterMode.LINEAR,
                true
            )
            shadowMap.bind(pass, "u_ShadowMap", shadowSampler)

            context.`vibrancy$skyMatrixLightDirColor`(
                0,
                skyMatrix,
                lightDirection.x, lightDirection.y, lightDirection.z,
                lightColor.x, lightColor.y, lightColor.z, lightColor.w
            )

            for (renderList in renderLists.iterator()) {
                val resources = renderList.region.resources ?: continue
                val batch = (renderList.region as RenderRegionExt).`vibrancy$getSkyLightBatch`(translucent, visMask, renderList) ?: continue

                if (!batch.isEmpty) {
                    pass.setVertexBuffer(0, resources.geometryBuffer.slice())

                    context.`vibrancy$lightOffset`(
                        96,
                        (renderList.region.originX - camera.intX) - camera.fracX,
                        (renderList.region.originY - camera.intY) - camera.fracY,
                        (renderList.region.originZ - camera.intZ) - camera.fracZ
                    )

                    batch.draw(context)
                    Vibrancy.drawCallsThisFrame++
                }
            }
        }
    }
}