package net.typho.vibrancy.storage

import com.mojang.blaze3d.opengl.GlRenderPass
import com.mojang.blaze3d.opengl.GlStateManager
import com.mojang.blaze3d.systems.RenderPass
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlIndexType
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.ai.behavior.SetWalkTargetAwayFrom.pos
import net.minecraft.world.level.chunk.LevelChunkSection
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.Vibrancy.isVisible
import net.typho.vibrancy.mixin.collection.DefaultChunkRendererAccessor
import net.typho.vibrancy.mixin.render.GlCommandEncoderAccessor
import net.typho.vibrancy.mixin.render.GlRenderPassAccessor
import net.typho.vibrancy.mixin.render.GlVertexArrayTessellationAccessor
import net.typho.vibrancy.mixin.render.RenderPassAccessor
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL12.*
import org.lwjgl.opengl.GL42.*
import org.lwjgl.system.MemoryUtil.NULL
import sun.jvm.hotspot.runtime.PerfMemory.capacity
import java.nio.BufferOverflowException

class SubtleLightSection(
    @JvmField
    val section: RenderSection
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
    var batchDirty = true
    @JvmField
    var textureDirty = true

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

    fun generateBatch() {
        for (pass in Vibrancy.solidPasses) {
            val storage = section.region.getStorage(pass) ?: continue
            val pMeshData = storage.getDataPointer(section.sectionIndex)
            val mask = SectionRenderDataUnsafe.getSliceMask(pMeshData)

            if (mask != 0) {
                DefaultChunkRendererAccessor.`vibrancy$addSharedIndexedDrawCommands`(batch, pMeshData, mask)
            }
        }
    }

    fun generateTexture() {
        @Suppress("UNNECESSARY_SAFE_CALL")
        Minecraft.getInstance().level!!.getChunk(section.chunkX, section.chunkZ)?.let { chunk ->
            chunk.getSection(chunk.getSectionIndexFromSectionY(section.chunkY))?.let { chunkSection ->
                repeat(SIZE) { x ->
                    repeat(SIZE) { y ->
                        repeat(SIZE) { z ->
                        }
                    }
                }
            }
        }
    }

    fun render(pass: RenderPass, camera: CameraTransform, viewport: Viewport): Boolean {
        if (!section.isVisible(viewport)) {
            return false
        }

        pass as RenderPassAccessor
        val backend = pass.`vibrancy$backend`()
        backend as GlRenderPass
        backend as GlRenderPassAccessor
        val encoder = backend.`vibrancy$encoder`()
        encoder as GlCommandEncoderAccessor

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
}