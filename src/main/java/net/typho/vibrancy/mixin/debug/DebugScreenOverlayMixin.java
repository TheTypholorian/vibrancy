package net.typho.vibrancy.mixin.debug;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.resources.Identifier;
import net.typho.vibrancy.Vibrancy;
import net.typho.vibrancy.debug.VibrancyDebugInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;

@Mixin(DebugScreenOverlay.class)
public class DebugScreenOverlayMixin {
    @Inject(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;nextStratum()V",
                    ordinal = 1
            )
    )
    private void extractRenderState(
            GuiGraphicsExtractor graphics,
            CallbackInfo ci,
            @Local Collection<Identifier> visibleEntries
    ) {
        if (visibleEntries.contains(Vibrancy.debugInfo)) {
            VibrancyDebugInfo.displayExtra(graphics);
        }
    }
}
