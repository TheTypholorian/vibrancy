package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.shaders.ShaderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ShaderType.class)
public enum ShaderTypeMixin {
    VIBRANCY_GEOMETRY("vibrancy:geometry", ".gsh");

    @Shadow
    ShaderTypeMixin(String name, String extension) {
    }
}
