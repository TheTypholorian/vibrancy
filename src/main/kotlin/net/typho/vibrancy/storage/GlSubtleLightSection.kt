package net.typho.vibrancy.storage

import com.mojang.blaze3d.opengl.GlRenderPass
import com.mojang.blaze3d.opengl.GlSampler
import com.mojang.blaze3d.opengl.GlStateManager
import com.mojang.blaze3d.opengl.Uniform
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.textures.GpuSampler
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.typho.vibrancy.GlExtensions
import net.typho.vibrancy.mixin.render.GlCommandEncoderAccessor
import net.typho.vibrancy.mixin.render.GlRenderPassAccessor
import net.typho.vibrancy.mixin.render.RenderPassAccessor
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL12.*
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL33.glBindSampler
import java.nio.ByteBuffer

open class GlSubtleLightSection(
    section: RenderSection
) : SubtleLightSection(section) {
    @JvmField
    val texture = glGenTextures()

    init {
        glBindTexture(GL_TEXTURE_3D, texture)

        GlExtensions.allocate3DTexture(GL_RGBA8, SIZE, SIZE, SIZE)
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)

        glBindTexture(GL_TEXTURE_3D, 0)
    }

    override fun upload(data: ByteBuffer) {
        glBindTexture(GL_TEXTURE_3D, texture)
        GlStateManager._pixelStore(GL_UNPACK_ALIGNMENT, 4)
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
            GL_RGBA,
            GL_UNSIGNED_BYTE,
            data
        )
        glBindTexture(GL_TEXTURE_3D, 0)
    }

    override fun bind(pass: RenderPass, name: String, sampler: GpuSampler) {
        pass as RenderPassAccessor
        val backend = pass.`vibrancy$backend`()
        backend as GlRenderPass
        backend as GlRenderPassAccessor
        val encoder = backend.`vibrancy$encoder`()
        encoder as GlCommandEncoderAccessor

        encoder.`vibrancy$trySetup`(backend, listOf())

        val lightTexUniform = (backend as GlRenderPassAccessor).`vibrancy$pipeline`().program.uniforms[name] as Uniform.Sampler

        GlStateManager._glUniform1i(lightTexUniform.location, lightTexUniform.samplerIndex)
        GlStateManager._activeTexture(GL_TEXTURE0 + lightTexUniform.samplerIndex)
        glBindTexture(GL_TEXTURE_3D, texture)
        glBindSampler(lightTexUniform.samplerIndex, (sampler as GlSampler).id)
    }

    override fun close() {
        super.close()
        glDeleteTextures(texture)
    }
}