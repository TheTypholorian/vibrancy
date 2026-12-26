package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.opengl.GlConst;
import com.mojang.blaze3d.shaders.ShaderType;
import net.typho.vibrancy.Vibrancy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static org.lwjgl.opengl.GL32.GL_GEOMETRY_SHADER;

@Mixin(GlConst.class)
public class GlConstMixin {
    @Inject(
            method = "toGl(Lcom/mojang/blaze3d/shaders/ShaderType;)I",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void toGl(ShaderType type, CallbackInfoReturnable<Integer> cir) {
        if (type == Vibrancy.geometryShaderType) {
            cir.setReturnValue(GL_GEOMETRY_SHADER);
        }
    }
}
