package net.typho.vibrancy.mixin.render;

import net.minecraft.client.renderer.RenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(RenderPipelines.class)
public class RenderPipelinesMixin {
    @ModifyConstant(
            method = "<clinit>",
            constant = @Constant(stringValue = "PER_FACE_LIGHTING")
    )
    private static String clinit(String constant) {
        return "NO_CARDINAL_LIGHTING"; // TODO
    }
}
