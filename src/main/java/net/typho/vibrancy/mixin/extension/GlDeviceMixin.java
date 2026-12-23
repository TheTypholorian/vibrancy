package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.opengl.GlProgram;
import com.mojang.blaze3d.opengl.GlShaderModule;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import net.typho.vibrancy.Vibrancy;
import net.typho.vibrancy.ext.RenderPipelineExt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GlDevice.class)
public abstract class GlDeviceMixin {
    @Shadow
    protected abstract GlShaderModule getOrCompileShader(Identifier id, ShaderType type, ShaderDefines defines, ShaderSource shaderSource);

    @Inject(
            method = "compileProgram",
            at = @At("HEAD")
    )
    private void compileProgram(
            RenderPipeline pipeline,
            ShaderSource shaderSource,
            CallbackInfoReturnable<GlProgram> cir,
            @Share(namespace = Vibrancy.MOD_ID, value = "geometryShader") LocalRef<GlShaderModule> geometryShader
    ) {
        ((RenderPipelineExt) pipeline).vibrancy$geometryShader().ifPresent(id -> {
            geometryShader.set(getOrCompileShader(id, ShaderType.VIBRANCY_GEOMETRY, pipeline.getShaderDefines(), shaderSource));
        });
    }
}
