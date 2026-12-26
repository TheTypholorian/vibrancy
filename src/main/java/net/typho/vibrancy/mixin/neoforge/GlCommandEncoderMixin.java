package net.typho.vibrancy.mixin.neoforge;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.opengl.GlCommandEncoder;
import com.mojang.blaze3d.opengl.GlRenderPass;
import com.mojang.blaze3d.opengl.Uniform;
import kotlin.collections.CollectionsKt;
import net.typho.vibrancy.VibrancyRenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

@Mixin(GlCommandEncoder.class)
public class GlCommandEncoderMixin {
    // neoforge adds a check if all textures are set, and subtle lights bind the texture themselves
    @SuppressWarnings("unchecked")
    @WrapOperation(
            method = "trySetup",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Set;iterator()Ljava/util/Iterator;"
            )
    )
    private <E> Iterator<E> trySetup(Set<E> instance, Operation<Iterator<E>> original, @Local(argsOnly = true) GlRenderPass pass) {
        if (pass.pipeline.info().equals(VibrancyRenderPipelines.subtleLight)) {
            instance = CollectionsKt.filterTo(
                    instance,
                    new HashSet<>(),
                    entry -> !((Map.Entry<String, Uniform.Sampler>) entry).getKey().equals("u_LightTex")
            );
        }

        return original.call(instance);
    }
}
