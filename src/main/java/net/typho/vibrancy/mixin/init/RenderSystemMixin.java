package net.typho.vibrancy.mixin.init;

import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import net.typho.vibrancy.EmptyTexture;
import net.typho.vibrancy.VibrancyRenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSystem.class)
public class RenderSystemMixin {
    @Inject(
            method = "initRenderer",
            at = @At("TAIL")
    )
    private static void initRenderer(GpuDevice device, CallbackInfo ci) {
        VibrancyRenderPipelines.initialize();
        EmptyTexture.initialize();
    }
}
