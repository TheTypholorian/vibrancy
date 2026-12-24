package net.typho.vibrancy.mixin.collection;

import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.typho.vibrancy.storage.EntityShadowBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer$Group")
public class RenderTypeFeatureRendererGroupMixin {
    @Shadow
    @Final
    private StagedVertexBuffer stagedBuffer;

    @Inject(
            method = "getOrAddDraw",
            at = @At("HEAD"),
            cancellable = true
    )
    private void getOrAddDraw(RenderType renderType, CallbackInfoReturnable<StagedVertexBuffer.Draw> cir) {
        if (stagedBuffer instanceof EntityShadowBuffer.Staged staged) {
            cir.setReturnValue(staged.appendDraw(renderType));
        }
    }
}
