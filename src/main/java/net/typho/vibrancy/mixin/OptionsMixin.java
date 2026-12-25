package net.typho.vibrancy.mixin;

import com.llamalad7.mixinextras.expression.Definition;
import com.llamalad7.mixinextras.expression.Expression;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Options.class)
public class OptionsMixin {
    @Definition(id = "createBoolean", method = "Lnet/minecraft/client/OptionInstance;createBoolean(Ljava/lang/String;Lnet/minecraft/client/OptionInstance$TooltipSupplier;ZLnet/minecraft/client/OptionInstance$ValueUpdateListener;)Lnet/minecraft/client/OptionInstance;")
    @Definition(id = "noTooltip", method = "Lnet/minecraft/client/OptionInstance;noTooltip()Lnet/minecraft/client/OptionInstance$TooltipSupplier;")
    @Expression("createBoolean('options.entityShadows', noTooltip(), true, ?)")
    @ModifyArg(
            method = "<init>",
            at = @At("MIXINEXTRAS:EXPRESSION")
    )
    private boolean init(boolean value) {
        return false;
    }
}
