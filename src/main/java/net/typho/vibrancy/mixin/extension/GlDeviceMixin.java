package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.opengl.GlProgram;
import com.mojang.blaze3d.opengl.GlShaderModule;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import net.typho.vibrancy.ThreadLocals;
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
    private void createGeometryShader(
            RenderPipeline pipeline,
            ShaderSource shaderSource,
            CallbackInfoReturnable<GlProgram> cir
    ) {
        ThreadLocals.glGeometryShader.remove();

        ((RenderPipelineExt) pipeline).vibrancy$geometryShader().ifPresent(id -> {
            ThreadLocals.glGeometryShader.set(getOrCompileShader(id, Vibrancy.geometryShaderType, pipeline.getShaderDefines(), shaderSource));
        });
    }

    @Inject(
            method = "compileProgram",
            at = @At("TAIL")
    )
    private void removeGeometryShader(
            RenderPipeline pipeline,
            ShaderSource shaderSource,
            CallbackInfoReturnable<GlProgram> cir
    ) {
        ThreadLocals.glGeometryShader.remove();
    }
}
