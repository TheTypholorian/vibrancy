package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.opengl.GlProgram;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vulkan.VulkanBindGroupLayout;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import com.mojang.blaze3d.vulkan.glsl.GlslCompiler;
import com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import net.typho.vibrancy.ThreadLocals;
import net.typho.vibrancy.Vibrancy;
import net.typho.vibrancy.ext.CompiledModulesExt;
import net.typho.vibrancy.ext.RenderPipelineExt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(VulkanDevice.class)
public abstract class VulkanDeviceMixin {
    @Shadow
    protected abstract IntermediaryShaderModule getOrCompileShader(Identifier id, ShaderType type, ShaderDefines defines, ShaderSource shaderSource);

    @Inject(
            method = "compilePipeline",
            at = @At("HEAD")
    )
    private void createGeometryShader(
            RenderPipeline pipeline,
            ShaderSource shaderSource,
            CallbackInfoReturnable<GlProgram> cir
    ) {
        ThreadLocals.vkGeometryShaderModule.remove();

        ((RenderPipelineExt) pipeline).vibrancy$geometryShader().ifPresent(id -> {
            ThreadLocals.vkGeometryShaderModule.set(getOrCompileShader(id, Vibrancy.geometryShaderType, pipeline.getShaderDefines(), shaderSource));
        });
    }

    @WrapOperation(
            method = "compilePipeline",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vulkan/VulkanRenderPipeline;compile(Lcom/mojang/blaze3d/vulkan/VulkanDevice;Lcom/mojang/blaze3d/vulkan/VulkanBindGroupLayout;Lcom/mojang/blaze3d/pipeline/RenderPipeline;JJ)Lcom/mojang/blaze3d/vulkan/VulkanRenderPipeline;"
            )
    )
    private VulkanRenderPipeline compilePipeline(
            VulkanDevice device,
            VulkanBindGroupLayout layout,
            RenderPipeline pipeline,
            long vertexModule,
            long fragmentModule,
            Operation<VulkanRenderPipeline> original,
            @Local GlslCompiler.CompiledModules modules
    ) {
        Long geometryId = ((CompiledModulesExt) (Object) modules).vibrancy$geometryId();

        if (geometryId == null) {
            return original.call(device, layout, pipeline, vertexModule, fragmentModule);
        } else {
            ThreadLocals.vkGeometryShader.set(geometryId);
            var result = original.call(device, layout, pipeline, vertexModule, fragmentModule);
            ThreadLocals.vkGeometryShader.remove();
            return result;
        }
    }

    @Inject(
            method = "compilePipeline",
            at = @At("TAIL")
    )
    private void removeGeometryShader(
            RenderPipeline pipeline,
            ShaderSource shaderSource,
            CallbackInfoReturnable<GlProgram> cir
    ) {
        ThreadLocals.vkGeometryShaderModule.remove();
    }
}
