package net.typho.vibrancy.mixin.atlas;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SpriteContents.class)
public interface SpriteContentsAccessor {
    @Accessor("originalImage")
    NativeImage vibrancy$originalImage();

    @Accessor("animatedTexture")
    SpriteContents.AnimatedTexture vibrancy$animatedTexture();
}
