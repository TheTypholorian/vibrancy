package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.expression.Definition;
import com.llamalad7.mixinextras.expression.Expression;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vulkan.glsl.GlslCompiler;
import com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule;
import com.mojang.blaze3d.vulkan.glsl.SpvSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(IntermediaryShaderModule.class)
public class IntermediaryShaderModuleMixin {
    @Definition(id = "sampler", local = @Local(type = SpvSampler.class))
    @Definition(id = "dimensions", method = "Lcom/mojang/blaze3d/vulkan/glsl/SpvSampler;dimensions()I")
    @Expression("sampler.dimensions() != 1")
    @ModifyExpressionValue(
            method = "rebind",
            at = @At("MIXINEXTRAS:EXPRESSION")
    )
    private static boolean allow3DTextures(
            boolean original,
            @Local SpvSampler sampler
    ) {
        return original && sampler.dimensions() != 2;
    }
}
