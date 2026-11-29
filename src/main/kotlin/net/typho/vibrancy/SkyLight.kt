package net.typho.vibrancy

import com.mojang.blaze3d.opengl.GlRenderPass
import com.mojang.blaze3d.opengl.GlStateManager
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.*
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlIndexType
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.util.ARGB
import net.minecraft.world.level.Level
import net.typho.vibrancy.ext.RenderRegionExt
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import net.typho.vibrancy.mixin.render.GlCommandEncoderAccessor
import net.typho.vibrancy.mixin.render.GlRenderPassAccessor
import net.typho.vibrancy.mixin.render.GlVertexArrayTessellationAccessor
import net.typho.vibrancy.mixin.render.RenderPassAccessor
import net.typho.vibrancy.util.ShadowMap
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL20.*
import org.lwjgl.opengl.GL32.nglMultiDrawElementsBaseVertex
import java.util.*
import kotlin.math.PI
import kotlin.math.sin

object SkyLight {
    const val TEXTURE_SIZE = 4096
    // TODO make a better way to create a depth-only fbo that doesn't cause memory leaks
    @JvmField
    val dummyColorShadowMap = RenderSystem.getDevice().createTexture(
        { "Dummy sky light shadow map (color)" },
        GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING,
        TextureFormat.RGBA8,
        TEXTURE_SIZE,
        TEXTURE_SIZE,
        1,
        1
    )
    @JvmField
    val dummyColorShadowMapView = RenderSystem.getDevice().createTextureView(dummyColorShadowMap)

    @JvmField
    val shadowMap = ShadowMap(TEXTURE_SIZE, TEXTURE_SIZE, "Sky light shadow map")

    @JvmField
    val solidPasses = listOf(DefaultTerrainRenderPasses.SOLID, DefaultTerrainRenderPasses.CUTOUT)

    // debug info
    const val NUM_SHADOW_MAPS = 1
    var isRendered = false
        private set
    var lightDirection = Vector3f(0f, 0f, 1f)
        private set
    var lightColor = Vector4f(0f)
        private set

    fun generateShadowMap(
        camera: CameraTransform,
        sectionManager: RenderSectionManager,
        skyMatrix: Matrix4f,
        colorTexture: GpuTextureView,
        depthTexture: GpuTextureView,
        indexedTessellation: Boolean,
        name: String,
        vararg passes: TerrainRenderPass
    ) {
        RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            { "Generate sky light $name shadow map" },
            colorTexture,
            OptionalInt.of(0),
            depthTexture,
            OptionalDouble.of(1.0)
        ).use { pass ->
            pass.setPipeline(Vibrancy.skyLightShadowMapPipeline)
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
                return
            }

            glUniformMatrix4fv(
                glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_SkyMat"), // TODO
                false,
                skyMatrix.get(FloatArray(16))
            )

            for (region in sectionManager.regions.loadedRegions) {
                val resources = region.resources ?: continue
                val tessellation = (if (indexedTessellation) resources.indexedTessellation else resources.tessellation) ?: continue
                tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?
                GlStateManager._glBindVertexArray(tessellation.`vibrancy$array`().handle())

                glUniform3f(
                    glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_LightOffset"), // TODO
                    (region.originX - camera.intX) - camera.fracX,
                    (region.originY - camera.intY) - camera.fracY,
                    (region.originZ - camera.intZ) - camera.fracZ
                )

                val batch = (region as RenderRegionExt).`vibrancy$getSkyLightShadowBatch`(false)

                if (!batch.isEmpty) {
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

    fun render(camera: CameraTransform, target: RenderTarget) {
        isRendered = false // set to true at end

        val level = Minecraft.getInstance().level ?: return

        if (level.dimension() === Level.NETHER) { // TODO
            return
        }

        val skyMatrix = Matrix4f()
        val tickDelta = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(false)

        if (level.dimensionType().hasEndFlashes()) { // TODO sky light registry
            if (Minecraft.getInstance().options.hideLightningFlash().get()) {
                return
            }

            val state = level.endFlashState() ?: return

            skyMatrix.rotateX(Math.toRadians(state.xAngle.toDouble()).toFloat())
            skyMatrix.rotateY(Math.toRadians(state.yAngle.toDouble() + 180).toFloat())

            var intensity = state.getIntensity(tickDelta)

            if (Minecraft.getInstance().gui.bossOverlay.shouldCreateWorldFog()) {
                intensity /= 3
            }

            val lightmapState = Minecraft.getInstance().gameRenderer.gameRenderState.lightmapRenderState
            lightColor = Vector4f(lightmapState.skyLightColor, 1.5f * intensity) // TODO
        } else {
            val skyRenderState = Minecraft.getInstance().gameRenderer.gameRenderState.levelRenderState.skyRenderState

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
                Vector3f(0f)
                    .add(sunColor.mul(blend.coerceAtLeast(0f), Vector3f()))
                    .add(moonColor.mul((-blend).coerceAtLeast(0f), Vector3f())),
                1f
            )
        }

        lightDirection = Vector4f(0f, 0f, -1f, 0f)
            .mul(skyMatrix.invert(Matrix4f())) // why do we have to invert the matrix? we'll probably never know
            .xyz(Vector3f())
        skyMatrix.scale(1f / 256) // TODO make scale customizable

        var visMask = ModelQuadFacing.UNASSIGNED.ordinal
        visMask = visMask or (if (lightDirection.x > 0) ModelQuadFacing.POS_X else ModelQuadFacing.NEG_X).ordinal
        visMask = visMask or (if (lightDirection.y > 0) ModelQuadFacing.POS_Y else ModelQuadFacing.NEG_Y).ordinal
        visMask = visMask or (if (lightDirection.z > 0) ModelQuadFacing.POS_Z else ModelQuadFacing.NEG_Y).ordinal

        val sectionManager = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`()
        generateShadowMap(camera, sectionManager, skyMatrix, dummyColorShadowMapView, shadowMap.solidDepthView, false, "solid", DefaultTerrainRenderPasses.SOLID, DefaultTerrainRenderPasses.CUTOUT)
        val translucentTexture = shadowMap.translucentLayerOrNew()
        generateShadowMap(camera, sectionManager, skyMatrix, translucentTexture.colorView, translucentTexture.depthView, true, "translucent", DefaultTerrainRenderPasses.TRANSLUCENT)

        RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            { "Render sky light" },
            target.colorTextureView!!,
            OptionalInt.empty(),
            target.depthTextureView!!,
            OptionalDouble.empty()
        ).use { pass ->
            pass.setPipeline(Vibrancy.skyLightRenderPipeline)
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

            val shadowSampler = RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE,
                AddressMode.CLAMP_TO_EDGE,
                FilterMode.LINEAR, // TODO
                FilterMode.LINEAR,
                true
            )
            val translucentTexture = shadowMap.translucentLayerOrNew()
            pass.bindTexture("u_ShadowTex", shadowMap.solidDepthView, shadowSampler)
            pass.bindTexture("u_TranslucentColorTex", translucentTexture.colorView, shadowSampler)
            pass.bindTexture("u_TranslucentDepthTex", translucentTexture.depthView, shadowSampler)

            pass as RenderPassAccessor
            val backend = pass.`vibrancy$backend`()
            backend as GlRenderPass
            backend as GlRenderPassAccessor
            val encoder = backend.`vibrancy$encoder`()
            encoder as GlCommandEncoderAccessor

            if (!encoder.`vibrancy$trySetup`(backend, listOf())) {
                return
            }

            glUniformMatrix4fv(
                glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_SkyMat"), // TODO
                false,
                skyMatrix.get(FloatArray(16))
            )
            glUniform3f(
                glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_LightDir"), // TODO
                lightDirection.x,
                lightDirection.y,
                lightDirection.z
            )
            glUniform4f(
                glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_LightColor"), // TODO
                lightColor.x,
                lightColor.y,
                lightColor.z,
                lightColor.w
            )

            for (region in sectionManager.regions.loadedRegions) {
                val resources = region.resources ?: continue
                val tessellation = resources.tessellation ?: continue // TODO
                tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?
                GlStateManager._glBindVertexArray(tessellation.`vibrancy$array`().handle())

                glUniform3f(
                    glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_WorldOffset"), // TODO
                    (region.originX - camera.intX) - camera.fracX,
                    (region.originY - camera.intY) - camera.fracY,
                    (region.originZ - camera.intZ) - camera.fracZ
                )
                glUniform3f(
                    glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_LightOffset"), // TODO
                    (region.originX - camera.intX) - camera.fracX,
                    (region.originY - camera.intY) - camera.fracY,
                    (region.originZ - camera.intZ) - camera.fracZ
                )

                val batch = (region as RenderRegionExt).`vibrancy$getSkyLightBatch`(false, visMask) ?: continue

                if (!batch.isEmpty) {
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

        isRendered = true
    }
}