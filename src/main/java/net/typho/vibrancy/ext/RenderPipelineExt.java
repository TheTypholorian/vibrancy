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
    }

    interface Snippet {
        Optional<Identifier> vibrancy$geometryShader();

        @ApiStatus.Internal
        void vibrancy$geometryShader(Optional<Identifier> shader);
    }
}
