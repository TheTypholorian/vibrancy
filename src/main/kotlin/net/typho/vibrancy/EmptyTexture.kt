package net.typho.vibrancy

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.GpuTexture
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import org.joml.Vector4f

object EmptyTexture {
    @JvmField
    val texture = RenderSystem.getDevice().createTexture(
        "Empty texture",
        GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_RENDER_ATTACHMENT or GpuTexture.USAGE_TEXTURE_BINDING,
        GpuFormat.RGBA8_UNORM,
        1,
        1,
        1,
        1
    ).also {
        RenderSystem.getDevice().createCommandEncoder().clearColorTexture(it, Vector4f(0f))
    }
    @JvmField
    val view = RenderSystem.getDevice().createTextureView(texture)

    init {
        ClientLifecycleEvents.CLIENT_STOPPING.register {
            view.close()
            texture.close()
        }
    }

    @JvmStatic
    fun initialize() = Unit
}