package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderPassDescriptor;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vulkan.VulkanCommandEncoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(VulkanCommandEncoder.class)
public class VulkanCommandEncoderMixin {
    @ModifyArg(
            method = "createRenderPass",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VkRenderingInfo;layerCount(I)Lorg/lwjgl/vulkan/VkRenderingInfo;"
            )
    )
    private int createRenderPass(
            int value,
            @Local(argsOnly = true) RenderPassDescriptor descriptor
    ) {
        RenderPassDescriptor.Attachment<?> mainAttachment;

        if (!descriptor.colorAttachments.isEmpty()) {
            mainAttachment = descriptor.colorAttachments.getFirst();
        } else {
            mainAttachment = descriptor.depthAttachment;
        }

        if ((mainAttachment.textureView().texture().usage() & GpuTexture.USAGE_CUBEMAP_COMPATIBLE) != 0) {
            return 6;
        }

        return value;
    }
}
