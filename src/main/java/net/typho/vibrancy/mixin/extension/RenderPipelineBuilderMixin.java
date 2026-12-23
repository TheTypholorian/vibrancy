package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.resources.Identifier;
import net.typho.vibrancy.ext.RenderPipelineExt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(RenderPipeline.Builder.class)
public class RenderPipelineBuilderMixin implements RenderPipelineExt.Builder {
    @Unique
    private Optional<Identifier> vibrancy$geometryShader = Optional.empty();

    @Override
    public void vibrancy$withGeometryShader(Identifier id) {
        vibrancy$geometryShader = Optional.of(id);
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
    }

    @ModifyReturnValue(
            method = "build",
            at = @At("RETURN")
    )
    private RenderPipeline build(RenderPipeline original) {
        ((RenderPipelineExt) original).vibrancy$geometryShader(vibrancy$geometryShader);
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
