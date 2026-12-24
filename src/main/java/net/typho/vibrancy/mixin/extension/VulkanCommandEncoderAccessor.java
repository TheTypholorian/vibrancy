package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.vulkan.VulkanCommandEncoder;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(VulkanCommandEncoder.class)
public interface VulkanCommandEncoderAccessor {
    @Invoker("textureInitCommandBuffer")
    VkCommandBuffer vibrancy$textureInitCommandBuffer();

    @Invoker("commandBuffer")
    VkCommandBuffer vibrancy$commandBuffer();

    @Invoker("memoryBarrier")
    void vibrancy$memoryBarrier(MemoryStack stack);
}
