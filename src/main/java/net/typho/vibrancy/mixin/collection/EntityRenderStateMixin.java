package net.typho.vibrancy.mixin.collection;

import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.typho.vibrancy.ext.EntityRenderStateExt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(EntityRenderState.class)
public class EntityRenderStateMixin implements EntityRenderStateExt {
    @Unique
    private int vibrancy$entityId = -1;

    @Override
    public int vibrancy$entityId() {
        return vibrancy$entityId;
    }

    @Override
    public void vibrancy$entityId(int id) {
        vibrancy$entityId = id;
    }
}
