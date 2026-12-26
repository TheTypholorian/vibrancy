package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.expression.Definition;
import com.llamalad7.mixinextras.expression.Expression;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vulkan.VulkanBindGroupLayout;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.glsl.*;
import net.typho.vibrancy.ThreadLocals;
import net.typho.vibrancy.Vibrancy;
import net.typho.vibrancy.ext.CompiledModulesExt;
import org.jspecify.annotations.Nullable;
import org.lwjgl.util.shaderc.Shaderc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

@Mixin(GlslCompiler.class)
public class GlslCompilerMixin {
    @Shadow
    private static void addToBindGroup(List<VulkanBindGroupLayout.Entry> entries, IntermediaryShaderModule shader, RenderPipeline pipeline) throws ShaderCompileException {
        throw new UnsupportedOperationException("Implemented via mixin");
    }

    @ModifyConstant(
            method = "createIntermediary",
            constant = @Constant(intValue = Shaderc.shaderc_vertex_shader, ordinal = 0)
    )
    private int createIntermediary(int constant, @Local(argsOnly = true) ShaderType type) {
        if (type == Vibrancy.geometryShaderType) {
            return Shaderc.shaderc_geometry_shader;
        }

        return constant;
    }

    @Inject(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vulkan/glsl/GlslCompiler;addToBindGroup(Ljava/util/List;Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V",
                    ordinal = 1
            )
    )
    private void compile(
            VulkanDevice device,
            RenderPipeline pipeline,
            IntermediaryShaderModule vertex,
            IntermediaryShaderModule fragment,
            CallbackInfoReturnable<GlslCompiler.CompiledModules> cir,
            @Local List<VulkanBindGroupLayout.Entry> entries
    ) throws ShaderCompileException {
        var geometryShader = ThreadLocals.vkGeometryShaderModule.get();

        //noinspection ConstantValue
        if (geometryShader != null) {
            addToBindGroup(entries, geometryShader, pipeline);
        }
    }

    @ModifyArg(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;rebind(Ljava/util/List;Ljava/util/List;)V",
                    ordinal = 1
            ),
            index = 0
    )
    private List<String> compile(
            List<String> inputs,
            @Local(ordinal = 0) List<VulkanBindGroupLayout.Entry> entries
    ) throws ShaderCompileException {
        var geometryShader = ThreadLocals.vkGeometryShaderModule.get();

        //noinspection ConstantValue
        if (geometryShader != null) {
            geometryShader.rebind(inputs, entries);

            List<String> geometryOutputNames = new ArrayList<>();

            for (SpvVariable output : geometryShader.outputs()) {
                geometryOutputNames.add(output.name());
            }

            return geometryOutputNames;
        }

        return inputs;
    }

    @Inject(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;createVulkanShaderModule(Lcom/mojang/blaze3d/vulkan/VulkanDevice;)J",
                    ordinal = 1
            )
    )
    private void compile(
            VulkanDevice device,
            RenderPipeline pipeline,
            IntermediaryShaderModule vertex,
            IntermediaryShaderModule fragment,
            CallbackInfoReturnable<GlslCompiler.CompiledModules> cir,
            @Share("geometryId") LocalRef<@Nullable Long> geometryId
    ) {
        var geometryShader = ThreadLocals.vkGeometryShaderModule.get();

        //noinspection ConstantValue
        if (geometryShader != null) {
            geometryId.set(geometryShader.createVulkanShaderModule(device));
        }
    }

    @ModifyReturnValue(
            method = "compile",
            at = @At("RETURN")
    )
    private GlslCompiler.CompiledModules compile(
            GlslCompiler.CompiledModules original,
            @Share("geometryId") LocalRef<@Nullable Long> geometryId
    ) {
        ((CompiledModulesExt) (Object) original).vibrancy$geometryId(geometryId.get());
        return original;
    }

    @Definition(id = "sampler", local = @Local(type = SpvSampler.class))
    @Definition(id = "dimensions", method = "Lcom/mojang/blaze3d/vulkan/glsl/SpvSampler;dimensions()I")
    @Expression("sampler.dimensions() != 1")
    @ModifyExpressionValue(
            method = "addToBindGroup",
            at = @At("MIXINEXTRAS:EXPRESSION")
    )
    private static boolean allow3DTextures(
            boolean original,
            @Local SpvSampler sampler
    ) {
        return original && sampler.dimensions() != 2;
    }
}
