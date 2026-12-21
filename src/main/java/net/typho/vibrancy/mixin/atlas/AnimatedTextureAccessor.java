package net.typho.vibrancy.mixin.atlas;

import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

@Mixin(SpriteContents.AnimatedTexture.class)
public interface AnimatedTextureAccessor {
    @Invoker("<init>")
    static SpriteContents.AnimatedTexture vibrancy$init(
            SpriteContents this$0,
            List<SpriteContents.FrameInfo> frames,
            int frameRowSize,
            boolean interpolateFrames
    ) {
        return null;
    }

    @Accessor("frameRowSize")
    int vibrancy$frameRowSize();

    @Accessor("interpolateFrames")
    boolean vibrancy$interpolateFrames();
}
