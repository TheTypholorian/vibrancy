package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import net.typho.vibrancy.ThreadLocals;
import net.typho.vibrancy.VibrancyRenderPipelines;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Struct;
import org.lwjgl.system.StructBuffer;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkPushConstantRange;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;

import static org.lwjgl.vulkan.VK10.*;

@Mixin(VulkanRenderPipeline.class)
public class VulkanRenderPipelineMixin {
    @Shadow
    @Final
    private VulkanDevice device;
    @Unique
    private final @Nullable Long vibrancy$geometryModule = ThreadLocals.vkGeometryShader.get();

    @Inject(
            method = "destroy",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VK12;vkDestroyShaderModule(Lorg/lwjgl/vulkan/VkDevice;JLorg/lwjgl/vulkan/VkAllocationCallbacks;)V",
                    ordinal = 1
            )
    )
    private void destroy(CallbackInfo ci) {
        if (vibrancy$geometryModule != null) {
            vkDestroyShaderModule(device.vkDevice(), vibrancy$geometryModule, null);
        }
    }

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
        Integer size = VibrancyRenderPipelines.pushConstantSizes.get(pipeline);

        if (size != null) {
            instance.pPushConstantRanges(VkPushConstantRange.calloc(1, stack)
                    .offset(0)
                    .size(size)
                    .stageFlags(VK_SHADER_STAGE_ALL));
        }

        return original.call(instance, value);
    }

    @ModifyConstant(
            method = "compile",
            constant = @Constant(intValue = 2, ordinal = 0)
    )
    private static int compile(int shaderCount) {
        //noinspection ConstantValue
        if (ThreadLocals.vkGeometryShader.get() != null) {
            return shaderCount + 1;
        }

        return shaderCount;
    }

    @WrapOperation(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/vulkan/VkPipelineShaderStageCreateInfo$Buffer;put(Lorg/lwjgl/system/Struct;)Lorg/lwjgl/system/StructBuffer;",
                    ordinal = 1
            )
    )
    private static StructBuffer<VkPipelineShaderStageCreateInfo, VkPipelineShaderStageCreateInfo.Buffer> compile(
            VkPipelineShaderStageCreateInfo.Buffer instance,
            Struct<VkPipelineShaderStageCreateInfo> struct,
            Operation<StructBuffer<VkPipelineShaderStageCreateInfo, VkPipelineShaderStageCreateInfo.Buffer>> original,
            @Local MemoryStack stack,
            @Local ByteBuffer nameMain
    ) {
        Long geometryShader = ThreadLocals.vkGeometryShader.get();

        //noinspection ConstantValue
        if (geometryShader != null) {
            instance.put(
                    VkPipelineShaderStageCreateInfo.calloc(stack)
                            .sType$Default()
                            .stage(VK_SHADER_STAGE_GEOMETRY_BIT)
                            .module(geometryShader)
                            .pName(nameMain)
            );
        }

        return original.call(instance, struct);
    }
}
