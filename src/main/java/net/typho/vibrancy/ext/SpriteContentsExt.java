package net.typho.vibrancy.ext;

import net.minecraft.client.renderer.texture.SpriteContents;

public interface SpriteContentsExt {
    boolean vibrancy$isMeaningfullyAnimated();

    void vibrancy$animatedTexture(SpriteContents.AnimatedTexture animatedTexture);
}
