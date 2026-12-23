package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.opengl.GlProgram;
import com.mojang.blaze3d.opengl.GlShaderModule;
import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.typho.vibrancy.ThreadLocals;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GlProgram.class)
public class GlProgramMixin {
    @Inject(
            method = "link",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/opengl/GlStateManager;glLinkProgram(I)V"
            )
    )
    private static void link(
            CallbackInfoReturnable<GlProgram> cir,
            @Local(ordinal = 0) int programId
    ) {
        var geometryShader = ThreadLocals.glGeometryShader.get();

        //noinspection ConstantValue
        if (geometryShader != null) {
            GlStateManager.glAttachShader(programId, geometryShader.getShaderId());
        }
    }
}
