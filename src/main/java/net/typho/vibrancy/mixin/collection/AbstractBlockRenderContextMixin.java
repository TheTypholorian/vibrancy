package net.typho.vibrancy.mixin.collection;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext;
import net.minecraft.world.level.block.state.BlockState;
import net.typho.vibrancy.BlockLightType;
import net.typho.vibrancy.storage.BlockLightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractBlockRenderContext.class)
public class AbstractBlockRenderContextMixin {
    @ModifyReturnValue(
            method = "shouldDrawSide",
            at = @At("RETURN")
    )
    private boolean shouldDrawSide(
            boolean original,
            @Local(ordinal = 0) BlockState neighborBlockState
    ) {
        if (!original) {
            if (BlockLightType.Raytraced.registry.containsKey(neighborBlockState)) {
                return true;
            }
        }

        return original;
    }
}
