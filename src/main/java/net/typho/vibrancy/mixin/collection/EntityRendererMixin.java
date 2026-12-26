package net.typho.vibrancy.mixin.collection;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.typho.vibrancy.Vibrancy;
import net.typho.vibrancy.ext.EntityRenderStateExt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
public class EntityRendererMixin<T extends Entity, S extends EntityRenderState> {
    @Inject(
            method = "extractRenderState",
            at = @At("HEAD")
    )
    private void extractRenderState(T entity, S state, float partialTicks, CallbackInfo ci) {
        ((EntityRenderStateExt) state).vibrancy$entityId(entity.getId());
    }
}
