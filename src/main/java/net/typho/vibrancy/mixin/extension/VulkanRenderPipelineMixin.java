package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import net.typho.vibrancy.Vibrancy;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPushConstantRange;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.LongBuffer;

import static org.lwjgl.vulkan.VK10.VK_SHADER_STAGE_ALL;

@Mixin(VulkanRenderPipeline.class)
public class VulkanRenderPipelineMixin {
    @WrapOperation(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VkPipelineLayoutCreateInfo;pSetLayouts(Ljava/nio/LongBuffer;)Lorg/lwjgl/vulkan/VkPipelineLayoutCreateInfo;"
            )
    )
    private static VkPipelineLayoutCreateInfo compile(
            VkPipelineLayoutCreateInfo instance,
            LongBuffer value,
            Operation<VkPipelineLayoutCreateInfo> original,
            @Local RenderPipeline pipeline,
            @Local MemoryStack stack
    ) {
        Integer size = Vibrancy.pushConstantSizes.get(pipeline);

        if (size != null) {
            instance.pPushConstantRanges(VkPushConstantRange.calloc(1, stack)
                    .offset(0)
                    .size(size)
                    .stageFlags(VK_SHADER_STAGE_ALL));
        }

        return original.call(instance, value);
    }
}
