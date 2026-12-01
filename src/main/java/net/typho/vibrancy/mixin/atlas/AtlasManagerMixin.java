package net.typho.vibrancy.mixin.atlas;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import kotlin.collections.CollectionsKt;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.typho.vibrancy.Vibrancy;
import org.jetbrains.annotations.NotNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Consumer;

@Mixin(AtlasManager.class)
public class AtlasManagerMixin {
    @SuppressWarnings("unchecked")
    @WrapOperation(
            method = "<clinit>",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/List;of([Ljava/lang/Object;)Ljava/util/List;"
            )
    )
    private static <E> List<E> clinit(@NotNull E[] elements, Operation<List<E>> original) {
        return (List<E>) CollectionsKt.plus(
                original.call((Object) elements),
                CollectionsKt.listOf(
                        new AtlasManager.AtlasConfig(Vibrancy.transmissionAtlasLocation, Vibrancy.transmissionAtlasId, true),
                        new AtlasManager.AtlasConfig(Vibrancy.materialAtlasLocation, Vibrancy.materialAtlasId, true)
                )
        );
    }

    @WrapOperation(
            method = "reload",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V"
            )
    )
    private void reload(
            List<AtlasManager.PendingStitch> instance,
            Consumer<AtlasManager.PendingStitch> consumer,
            Operation<Void> original
    ) {
        original.call(CollectionsKt.filter(instance, stitch -> !stitch.entry().config().definitionLocation().getNamespace().equals(Vibrancy.MOD_ID)), consumer);
        // TODO stitch vibrancy atlases
    }
}
