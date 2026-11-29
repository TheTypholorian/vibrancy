package net.typho.vibrancy.mixin.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Transparency;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import net.minecraft.util.ARGB;
import net.typho.vibrancy.ext.SpriteContentsExt;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Iterator;
import java.util.List;
import java.util.Optional;

@Mixin(SpriteContents.class)
public class SpriteContentsMixin implements SpriteContentsExt {
    @Shadow
    @Final
    private int width;
    @Shadow
    @Final
    private int height;
    @Shadow
    @Final
    private SpriteContents.AnimatedTexture animatedTexture;
    @Shadow
    @Final
    private Transparency transparency;
    @Unique
    private boolean vibrancy$isMeaningfullyAnimated = false;

    @Inject(
            method = "<init>(Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/resources/metadata/animation/FrameSize;Lcom/mojang/blaze3d/platform/NativeImage;Ljava/util/Optional;Ljava/util/List;Ljava/util/Optional;)V",
            at = @At("TAIL")
    )
    private void init(
            Identifier name,
            FrameSize frameSize,
            NativeImage image,
            Optional<AnimationMetadataSection> animationInfo,
            List<MetadataSectionType.WithValue<?>> additionalMetadata,
            Optional<TextureMetadataSection> textureInfo,
            CallbackInfo ci
    ) {
        if (animatedTexture == null) {
            return;
        }

        if (animatedTexture.frames.size() <= 1) {
            return;
        }

        if (transparency.hasTranslucent()) {
            vibrancy$isMeaningfullyAnimated = true;
            return;
        }

        Iterator<SpriteContents.FrameInfo> iterator = animatedTexture.frames.iterator();
        iterator.next(); // don't bother comparing the first frame against itself

        while (iterator.hasNext()) {
            SpriteContents.FrameInfo frame = iterator.next();
            int frameX = animatedTexture.getFrameX(frame.index()) * width;
            int frameY = animatedTexture.getFrameY(frame.index()) * height;

            for (int x = 0; x < width; x++) {
                for (int y = 0; y < width; y++) {
                    int firstColor = image.getPixel(x, y);
                    int currentColor = image.getPixel(x + frameX, y + frameY);

                    if (ARGB.alpha(firstColor) != ARGB.alpha(currentColor)) {
                        vibrancy$isMeaningfullyAnimated = true;
                        return;
                    }
                }
            }
        }
    }

    @Override
    public boolean vibrancy$isMeaningfullyAnimated() {
        return vibrancy$isMeaningfullyAnimated;
    }
}
