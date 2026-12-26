package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.resources.Identifier;
import net.typho.vibrancy.ext.RenderPipelineExt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(RenderPipeline.Builder.class)
public class RenderPipelineBuilderMixin implements RenderPipelineExt.Builder {
    @Unique
    private Optional<Identifier> vibrancy$geometryShader = Optional.empty();
    @Unique
    private boolean vibrancy$depthOnly;

    @Override
    public void vibrancy$withGeometryShader(Identifier id) {
        vibrancy$geometryShader = Optional.of(id);
    }

    @Override
    public void vibrancy$withDepthOnly() {
        vibrancy$depthOnly = true;
    }

    @Inject(
            method = "withSnippet",
            at = @At("HEAD")
    )
    private void withSnippet(RenderPipeline.Snippet snippet, CallbackInfo ci) {
        var ext = (RenderPipelineExt.Snippet) (Object) snippet;

        if (ext.vibrancy$geometryShader().isPresent()) {
            vibrancy$geometryShader = ext.vibrancy$geometryShader();
        }

        if (ext.vibrancy$depthOnly()) {
            vibrancy$depthOnly = true;
        }
    }

    @ModifyArg(
            method = "build",
            at = @At(
                    value = "INVOKE",
                    //? if fabric {
                    /*target = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;<init>(Lnet/minecraft/resources/Identifier;Lnet/minecraft/resources/Identifier;Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/renderer/ShaderDefines;Ljava/util/List;[Lcom/mojang/blaze3d/pipeline/ColorTargetState;Lcom/mojang/blaze3d/pipeline/DepthStencilState;Lcom/mojang/blaze3d/platform/PolygonMode;Z[Lcom/mojang/blaze3d/vertex/VertexFormat;Lcom/mojang/blaze3d/PrimitiveTopology;I)V"
                    *///? elif neoforge {
                    target = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;<init>(Lnet/minecraft/resources/Identifier;Lnet/minecraft/resources/Identifier;Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/renderer/ShaderDefines;Ljava/util/List;[Lcom/mojang/blaze3d/pipeline/ColorTargetState;Lcom/mojang/blaze3d/pipeline/DepthStencilState;Lcom/mojang/blaze3d/platform/PolygonMode;Z[Lcom/mojang/blaze3d/vertex/VertexFormat;Lcom/mojang/blaze3d/PrimitiveTopology;Ljava/util/Optional;I)V"
                    //? }
            )
    )
    private ColorTargetState[] build(ColorTargetState[] states) {
        if (vibrancy$depthOnly) {
            return new ColorTargetState[0];
        } else {
            return states;
        }
    }

    @ModifyReturnValue(
            method = "build",
            at = @At("RETURN")
    )
    private RenderPipeline build(RenderPipeline original) {
        var ext = (RenderPipelineExt) original;
        ext.vibrancy$geometryShader(vibrancy$geometryShader);
        return original;
    }

    @ModifyReturnValue(
            method = "buildSnippet",
            at = @At("RETURN")
    )
    private RenderPipeline.Snippet buildSnippet(RenderPipeline.Snippet original) {
        ((RenderPipelineExt.Snippet) (Object) original).vibrancy$geometryShader(vibrancy$geometryShader);
        return original;
    }
}
