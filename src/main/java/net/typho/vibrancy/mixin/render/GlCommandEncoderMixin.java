package net.typho.vibrancy.mixin.render;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.opengl.GlCommandEncoder;
import com.mojang.blaze3d.opengl.GlRenderPass;
import net.typho.vibrancy.Vibrancy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GlCommandEncoder.class)
public class GlCommandEncoderMixin {
    @WrapWithCondition(
            method = "trySetup",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/opengl/GlStateManager;_texParameter(III)V"
            )
    )
    private boolean trySetup(
            int target,
            int name,
            int value,
            @Local(argsOnly = true) GlRenderPass pass
    ) {
        // skip these stupid tex parameter calls for our pipelines since we don't need them and they're laggy
        return !((GlRenderPassAccessor) pass).vibrancy$pipeline().info().getLocation().getNamespace().equals(Vibrancy.MOD_ID);
    }
}
