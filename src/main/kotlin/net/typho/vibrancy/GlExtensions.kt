package net.typho.vibrancy

import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.GL_RGB
import org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL12.GL_TEXTURE_3D
import org.lwjgl.opengl.GL12.glTexImage3D
import org.lwjgl.opengl.GL42.glTexStorage3D
import org.lwjgl.system.MemoryUtil.NULL

object GlExtensions {
    // glTexStorage3D
    @JvmField
    val arbTextureStorage = GL.getCapabilities().GL_ARB_texture_storage

    @JvmStatic
    fun allocate3DTexture(format: Int, width: Int, height: Int, depth: Int) {
        if (arbTextureStorage) {
            glTexStorage3D(GL_TEXTURE_3D, 1, format, width, height, depth)
        } else {
            glTexImage3D(GL_TEXTURE_3D, 0, format, width, height, depth, 0, GL_RGB, GL_UNSIGNED_BYTE, NULL)
        }
    }
}