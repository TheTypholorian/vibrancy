package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.vulkan.VulkanGpuTextureView;
import net.typho.vibrancy.ThreadLocals;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

import static org.lwjgl.vulkan.VK10.*;

@Mixin(VulkanGpuTextureView.class)
public class VulkanGpuTextureViewMixin {
    @ModifyArg(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VkImageViewCreateInfo;viewType(I)Lorg/lwjgl/vulkan/VkImageViewCreateInfo;"
            )
    )
    private int viewType(int viewType) {
        //noinspection ConstantValue
        if (ThreadLocals.vkCreating2DArrayTextureView.get() != null) {
            return VK_IMAGE_VIEW_TYPE_2D_ARRAY;
        }

        return viewType;
    }
}
