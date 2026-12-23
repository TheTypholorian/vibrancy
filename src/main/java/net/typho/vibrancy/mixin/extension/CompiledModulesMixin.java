package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.vulkan.glsl.GlslCompiler;
import net.typho.vibrancy.ext.CompiledModulesExt;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(GlslCompiler.CompiledModules.class)
public class CompiledModulesMixin implements CompiledModulesExt {
    @Unique
    private @Nullable Long vibrancy$geometryId;

    @Override
    public @Nullable Long vibrancy$geometryId() {
        return vibrancy$geometryId;
    }

    @Override
    public void vibrancy$geometryId(@Nullable Long id) {
        vibrancy$geometryId = id;
    }
}
