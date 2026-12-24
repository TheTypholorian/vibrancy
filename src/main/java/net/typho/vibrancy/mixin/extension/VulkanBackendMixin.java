package net.typho.vibrancy.mixin.extension;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vulkan.VulkanBackend;
import com.mojang.blaze3d.vulkan.init.VulkanFeature;
import org.lwjgl.vulkan.VkPhysicalDeviceFeatures;
import org.spongepowered.asm.mixin.Debug;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashSet;
import java.util.Set;

import static com.mojang.blaze3d.vulkan.VulkanBackend.VK10_FEATURES_STRUCT;

@Mixin(VulkanBackend.class)
public class VulkanBackendMixin {
    @SuppressWarnings("unchecked")
    @WrapOperation(
            method = "<clinit>",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Set;of(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/Set;"
            )
    )
    private static <E> Set<E> requiredFeatures(E e1, E e2, E e3, E e4, E e5, E e6, E e7, E e8, E e9, Operation<Set<E>> original) {
        var set = new HashSet<>(original.call(e1, e2, e3, e4, e5, e6, e7, e8, e9));
        set.add((E) new VulkanFeature(VK10_FEATURES_STRUCT, "geometryShader", VkPhysicalDeviceFeatures.GEOMETRYSHADER));
        return set;
    }
}
