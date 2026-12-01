package net.typho.vibrancy.mixin.atlas;

import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Mixin(SpriteLoader.class)
public interface SpriteLoaderAccessor {
    @Invoker("runSpriteSuppliers")
    static CompletableFuture<List<SpriteContents>> vibrancy$runSpriteSuppliers(
            SpriteResourceLoader resourceLoader,
            List<SpriteSource.Loader> sprites,
            Executor executor
    ) {
        return null;
    }
}
