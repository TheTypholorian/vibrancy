package net.typho.vibrancy.mixin.neoforge;

import net.minecraft.client.renderer.LevelRenderer;
import net.typho.vibrancy.Vibrancy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
    @Inject(
            method = "lambda$addMainPass$0",
            at = @At("HEAD")
    )
    private void startMain(CallbackInfo ci) {
        Vibrancy.startMain();
    }
}
