package net.typho.vibrancy.mixin.atlas;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import kotlin.collections.CollectionsKt;
import kotlin.text.StringsKt;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceList;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.typho.vibrancy.Vibrancy;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

@Mixin(AtlasManager.class)
public class AtlasManagerMixin {
    @Shadow
    @Final
    private static Logger LOGGER;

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
                        new AtlasManager.AtlasConfig(Vibrancy.materialAtlasLocation, Vibrancy.materialAtlasId, true)
                )
        );
    }

    @SuppressWarnings("deprecation")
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
            Operation<Void> original,
            @Local(argsOnly = true, ordinal = 0) Executor executor,
            @Local ResourceManager resourceManager
    ) {
        original.call(CollectionsKt.filter(instance, stitch -> !stitch.entry().config().definitionLocation().getNamespace().equals(Vibrancy.MOD_ID)), consumer);

        CollectionsKt.filter(instance, stitch -> stitch.entry().config().definitionLocation().getNamespace().equals(Vibrancy.MOD_ID)).forEach(pending -> {
            SpriteResourceLoader resourceLoader = SpriteResourceLoader.create(pending.entry().config().additionalMetadata());

            CompletableFuture.supplyAsync(() -> SpriteSourceList.load(resourceManager, pending.entry().config().definitionLocation()).list(resourceManager))
                    .thenCompose(sprites -> SpriteLoaderAccessor.vibrancy$runSpriteSuppliers(resourceLoader, sprites, executor))
                    .thenApply(sprites -> {
                        String path = pending.entry().config().definitionLocation().getPath();
                        String type = StringsKt.substringAfterLast(path, '/', "");
                        Identifier mainAtlasId = Identifier.bySeparator(StringsKt.substringBeforeLast(path, '/', path), '/');
                        SpriteLoader.Preparations mainAtlas;

                        try {
                            mainAtlas = CollectionsKt.first(instance, stitch -> stitch.entry().config().definitionLocation().equals(mainAtlasId)).preparations().get();
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }

                        var map = new HashMap<Identifier, TextureAtlasSprite>();

                        for (SpriteContents sprite : sprites) {
                            TextureAtlasSprite mainSprite = mainAtlas.getSprite(sprite.name());

                            if (mainSprite == null) {
                                LOGGER.error("(Vibrancy) Sprite {} does not exist in atlas {}", sprite.name(), mainAtlasId);
                            } else {
                                map.put(sprite.name(), TextureAtlasSpriteAccessor.init(
                                        pending.entry().atlas().location(),
                                        sprite,
                                        mainAtlas.width(),
                                        mainAtlas.height(),
                                        mainSprite.getX(),
                                        mainSprite.getY(),
                                        ((TextureAtlasSpriteAccessor) mainSprite).vibrancy$padding()
                                ));
                            }
                        }

                        mainAtlas.regions().forEach((id, sprite) -> {
                            if (!map.containsKey(id)) {
                                map.put(id, TextureAtlasSpriteAccessor.init(
                                        pending.entry().atlas().location(),
                                        Vibrancy.getMissingSpriteForOverlay(
                                                type,
                                                sprite,
                                                id
                                        ),
                                        mainAtlas.width(),
                                        mainAtlas.height(),
                                        sprite.getX(),
                                        sprite.getY(),
                                        ((TextureAtlasSpriteAccessor) sprite).vibrancy$padding()
                                ));
                            }
                        });

                        return new SpriteLoader.Preparations(
                                mainAtlas.width(),
                                mainAtlas.height(),
                                mainAtlas.mipLevel(),
                                map.get(MissingTextureAtlasSprite.getLocation()),
                                map,
                                CompletableFuture.runAsync(() -> map.values().forEach(s -> s.contents().increaseMipLevel(mainAtlas.mipLevel())), executor)
                        );
                    })
                    .whenComplete((value, throwable) -> {
                        if (value != null) {
                            pending.preparations().complete(value);
                        } else {
                            pending.preparations().completeExceptionally(throwable);
                        }
                    });
        });
    }

    @Inject(
            method = "lambda$updateSpriteMaps$0",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void updateSpriteMaps(
            Map<Identifier, TextureAtlasSprite> globalSpriteLookup,
            SpriteId id,
            TextureAtlasSprite sprite,
            CallbackInfo ci
    ) {
        if (id.atlasLocation().equals(Vibrancy.materialAtlasLocation)) {
            ci.cancel();
        }
    }
}
