package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.vulkan.VulkanRenderPass;
import net.typho.vibrancy.ThreadLocals;
import net.typho.vibrancy.Vibrancy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(VulkanRenderPass.class)
public class VulkanRenderPassMixin {
    @ModifyArg(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VkViewport$Buffer;x(F)Lorg/lwjgl/vulkan/VkViewport$Buffer;"
            )
    )
    private float viewportX(float x) {
        var viewport = ThreadLocals.currentViewport.get();

        //noinspection ConstantValue
        if (viewport != null) {
            return viewport.x;
        }

        return x;
    }

    @ModifyArg(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VkViewport$Buffer;y(F)Lorg/lwjgl/vulkan/VkViewport$Buffer;"
            )
    )
    private float viewportY(float y) {
        var viewport = ThreadLocals.currentViewport.get();

        //noinspection ConstantValue
        if (viewport != null) {
            return viewport.y;
        }

        return y;
    }

    @ModifyArg(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VkViewport$Buffer;width(F)Lorg/lwjgl/vulkan/VkViewport$Buffer;"
            )
    )
    private float viewportWidth(float width) {
        var viewport = ThreadLocals.currentViewport.get();

        //noinspection ConstantValue
        if (viewport != null) {
            return viewport.width;
        }

        return width;
    }

    @ModifyArg(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VkViewport$Buffer;height(F)Lorg/lwjgl/vulkan/VkViewport$Buffer;"
            )
    )
    private float viewportHeight(float height) {
        var viewport = ThreadLocals.currentViewport.get();

        //noinspection ConstantValue
        if (viewport != null) {
            return viewport.height;
        }

        return height;
    }
}
