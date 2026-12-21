package net.typho.vibrancy.mixin.collection;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.typho.vibrancy.BlockLightType;
import net.typho.vibrancy.storage.BlockLightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Block.class)
public class BlockMixin {
    @ModifyReturnValue(
            method = "shouldRenderFace",
            at = @At("RETURN")
    )
    private static boolean shouldRenderFace(
            boolean original,
            @Local(argsOnly = true, ordinal = 0) BlockState state
    ) {
        if (!original) {
            if (BlockLightType.Raytraced.registry.containsKey(state)) {
                return true;
            }
        }

        return original;
    }
}
