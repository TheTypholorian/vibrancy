package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.opengl.GlCommandEncoder;
import net.typho.vibrancy.ThreadLocals;
import net.typho.vibrancy.Vibrancy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(GlCommandEncoder.class)
public class GlCommandEncoderMixin {
    @ModifyArgs(
            method = "createRenderPass",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/opengl/GlStateManager;_viewport(IIII)V"
            )
    )
    private void createRenderPass(Args args) {
        var viewport = ThreadLocals.currentViewport.get();

        //noinspection ConstantValue
        if (viewport != null) {
            args.set(0, viewport.x);
            args.set(1, viewport.y);
            args.set(2, viewport.width);
            args.set(3, viewport.height);
        }
    }
}
