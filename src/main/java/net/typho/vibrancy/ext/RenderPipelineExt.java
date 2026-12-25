package net.typho.vibrancy.ext;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.ApiStatus;

import java.util.Optional;

public interface RenderPipelineExt {
    Optional<Identifier> vibrancy$geometryShader();

    @ApiStatus.Internal
    void vibrancy$geometryShader(Optional<Identifier> shader);

    interface Builder {
        void vibrancy$withGeometryShader(Identifier id);

        void vibrancy$withDepthOnly();
    }

    interface Snippet {
        Optional<Identifier> vibrancy$geometryShader();

        @ApiStatus.Internal
        void vibrancy$geometryShader(Optional<Identifier> shader);

        boolean vibrancy$depthOnly();

        @ApiStatus.Internal
        void vibrancy$withDepthOnly();
    }
}
