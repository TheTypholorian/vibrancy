package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.resources.Identifier;
import net.typho.vibrancy.ext.RenderPipelineExt;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.Optional;

@Mixin(RenderPipeline.Snippet.class)
public class RenderPipelineSnippetMixin implements RenderPipelineExt.Snippet {
    @Unique
    private Optional<Identifier> vibrancy$geometryShader;
    @Unique
    private boolean vibrancy$depthOnly;

    @Override
    public Optional<Identifier> vibrancy$geometryShader() {
        return vibrancy$geometryShader;
    }

    @Override
    public void vibrancy$geometryShader(Optional<Identifier> shader) {
        vibrancy$geometryShader = shader;
    }

    @Override
    public boolean vibrancy$depthOnly() {
        return vibrancy$depthOnly;
    }

    @Override
    public void vibrancy$withDepthOnly() {
        vibrancy$depthOnly = true;
    }
}
