package net.typho.vibrancy.storage

import com.mojang.blaze3d.opengl.GlRenderPass
import com.mojang.blaze3d.opengl.GlSampler
import com.mojang.blaze3d.opengl.GlStateManager
import com.mojang.blaze3d.opengl.Uniform
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlIndexType
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.level.chunk.LevelChunkSection
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.Vibrancy.isVisible
import net.typho.vibrancy.mixin.collection.DefaultChunkRendererAccessor
import net.typho.vibrancy.mixin.render.GlCommandEncoderAccessor
import net.typho.vibrancy.mixin.render.GlRenderPassAccessor
import net.typho.vibrancy.mixin.render.GlVertexArrayTessellationAccessor
import net.typho.vibrancy.mixin.render.RenderPassAccessor
import net.typho.vibrancy.storage.BlockLightStorage.Companion.isSubtleLight
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL12.*
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL20.glGetUniformLocation
import org.lwjgl.opengl.GL20.glUniform3f
import org.lwjgl.opengl.GL32.nglMultiDrawElementsBaseVertex
import org.lwjgl.opengl.GL33.glBindSampler
import org.lwjgl.opengl.GL42.glTexStorage3D
import org.lwjgl.system.MemoryUtil.NULL
import java.nio.ByteBuffer
import java.nio.ByteOrder

open class SubtleLightSection(
    @JvmField
    var section: RenderSection
) : AutoCloseable {
    companion object {
        const val SIZE = LevelChunkSection.SECTION_WIDTH + 2 // padding

        var count = 0
            private set
    }

    @JvmField
    val batch = MultiDrawBatch(ModelQuadFacing.ALL * Vibrancy.solidPasses.size)
    @JvmField
    val texture = glGenTextures()
    @JvmField
    var collectDirty = true
    @JvmField
    var updateDirty = true

    // debug info
    @JvmField
    var numCollects = 0
    @JvmField
    var numUpdates = 0

    init {
        count++

        glBindTexture(GL_TEXTURE_3D, texture)

        if (GL.getCapabilities().GL_ARB_texture_storage) {
            glTexStorage3D(GL_TEXTURE_3D, 1, GL_RGB8, SIZE, SIZE, SIZE)
        } else {
            glTexImage3D(GL_TEXTURE_3D, 0, GL_RGB8, SIZE, SIZE, SIZE, 0, GL_RGB, GL_UNSIGNED_BYTE, NULL)
        }

        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)

        glBindTexture(GL_TEXTURE_3D, 0)
    }

    override fun close() {
        count--
        batch.delete()
        glDeleteTextures(texture)
    }

    fun collect() {
        batch.clear()

        for (pass in Vibrancy.solidPasses) {
            val storage = section.region.getStorage(pass) ?: continue
            val pMeshData = storage.getDataPointer(section.sectionIndex)
            val mask = SectionRenderDataUnsafe.getSliceMask(pMeshData)

            if (mask != 0) {
                DefaultChunkRendererAccessor.`vibrancy$addSharedIndexedDrawCommands`(batch, pMeshData, mask)
            }
        }
    }

    fun update() {
        val level = Minecraft.getInstance().level!!
        val data = ByteBuffer.allocateDirect(SIZE * SIZE * SIZE * 3)
        data.order(ByteOrder.nativeOrder())

        val pos = BlockPos.MutableBlockPos()
        val origin = section.position.origin()

        repeat(SIZE) { x ->
            pos.x = origin.x + x - 1

            repeat(SIZE) { y ->
                val yIndex = x + y * SIZE
                pos.y = origin.y + y - 1

                repeat(SIZE) { z ->
                    pos.z = origin.z + z - 1

                    val block = level.getBlockState(pos)

                    if (block.isSubtleLight()) {
                        val index = (yIndex + z * SIZE * SIZE) * 3
                        data.put(index, 217.toByte()) // red
                        data.put(index + 1, 145.toByte()) // green
                        data.put(index + 2, 15.toByte()) // blue
                    }
                }
            }
        }

        glBindTexture(GL_TEXTURE_3D, texture)
        GlStateManager._pixelStore(GL_UNPACK_ALIGNMENT, 1)
        GlStateManager._pixelStore(GL_UNPACK_ROW_LENGTH, 0)
        GlStateManager._pixelStore(GL_UNPACK_SKIP_ROWS, 0)
        GlStateManager._pixelStore(GL_UNPACK_SKIP_PIXELS, 0)
        GlStateManager._pixelStore(GL_UNPACK_IMAGE_HEIGHT, 0)
        GlStateManager._pixelStore(GL_UNPACK_SKIP_IMAGES, 0)
        glTexSubImage3D(
            GL_TEXTURE_3D,
            0,
            0,
            0,
            0,
            SIZE,
            SIZE,
            SIZE,
            GL_RGB,
            GL_UNSIGNED_BYTE,
            data
        )
        glBindTexture(GL_TEXTURE_3D, 0)
    }

    fun render(pass: RenderPass, camera: CameraTransform, viewport: Viewport): Boolean {
        if (!section.isVisible(viewport)) {
            return false
        }

        val resources = section.region.resources ?: return false
        val tessellation = resources.tessellation ?: return false
        tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?

        pass as RenderPassAccessor
        val backend = pass.`vibrancy$backend`()
        backend as GlRenderPass
        backend as GlRenderPassAccessor
        val encoder = backend.`vibrancy$encoder`()
        encoder as GlCommandEncoderAccessor

        val lightTexUniform = (backend as GlRenderPassAccessor).`vibrancy$pipeline`().program.uniforms["u_LightTex"] as Uniform.Sampler

        val lightSampler = RenderSystem.getSamplerCache().getSampler(
            AddressMode.CLAMP_TO_EDGE,
            AddressMode.CLAMP_TO_EDGE,
            FilterMode.LINEAR, // TODO
            FilterMode.LINEAR,
            true
        )

        GlStateManager._glUniform1i(lightTexUniform.location, lightTexUniform.samplerIndex)
        GlStateManager._activeTexture(GL_TEXTURE0 + lightTexUniform.samplerIndex)
        glBindTexture(GL_TEXTURE_3D, texture)
        glBindSampler(lightTexUniform.samplerIndex, (lightSampler as GlSampler).id)

        glUniform3f(
            glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_WorldOffset"), // TODO
            (section.region.originX - camera.intX) - camera.fracX,
            (section.region.originY - camera.intY) - camera.fracY,
            (section.region.originZ - camera.intZ) - camera.fracZ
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

        return true
    }
}