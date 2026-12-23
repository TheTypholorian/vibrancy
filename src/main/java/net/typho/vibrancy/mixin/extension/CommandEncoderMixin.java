package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.expression.Definition;
import com.llamalad7.mixinextras.expression.Expression;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CommandEncoder.class)
public class CommandEncoderMixin {
    @Definition(id = "colorTexture", local = @Local(type = GpuTexture.class, name = "colorTexture", argsOnly = true))
    @Definition(id = "getDepthOrLayers", method = "Lcom/mojang/blaze3d/textures/GpuTexture;getDepthOrLayers()I")
    @Expression("colorTexture.getDepthOrLayers() > 1")
    @ModifyExpressionValue(
            method = {"verifyColorTexture", "verifyDepthTexture"},
            at = @At("MIXINEXTRAS:EXPRESSION")
    )
    private boolean allowClearingCubemaps1(boolean original) {
        return false;
    }

    @Definition(id = "colorTexture", local = @Local(type = GpuTextureView.class, name = "colorTexture"))
    @Definition(id = "texture", method = "Lcom/mojang/blaze3d/textures/GpuTextureView;texture()Lcom/mojang/blaze3d/textures/GpuTexture;")
    @Definition(id = "getDepthOrLayers", method = "Lcom/mojang/blaze3d/textures/GpuTexture;getDepthOrLayers()I")
    @Expression("colorTexture.texture().getDepthOrLayers() > 1")
    @ModifyExpressionValue(
            method = "createRenderPass(Lcom/mojang/blaze3d/systems/RenderPassDescriptor;)Lcom/mojang/blaze3d/systems/RenderPass;",
            at = @At("MIXINEXTRAS:EXPRESSION")
    )
    private boolean allowClearingCubemaps2(boolean original) {
        return false;
    }

    @Definition(id = "depthTexture", local = @Local(type = GpuTextureView.class, name = "depthTexture"))
    @Definition(id = "texture", method = "Lcom/mojang/blaze3d/textures/GpuTextureView;texture()Lcom/mojang/blaze3d/textures/GpuTexture;")
    @Definition(id = "getDepthOrLayers", method = "Lcom/mojang/blaze3d/textures/GpuTexture;getDepthOrLayers()I")
    @Expression("depthTexture.texture().getDepthOrLayers() > 1")
    @ModifyExpressionValue(
            method = "createRenderPass(Lcom/mojang/blaze3d/systems/RenderPassDescriptor;)Lcom/mojang/blaze3d/systems/RenderPass;",
            at = @At("MIXINEXTRAS:EXPRESSION")
    )
    private boolean allowClearingCubemaps3(boolean original) {
        return false;
    }
}
