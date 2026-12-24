package net.typho.vibrancy.mixin.extension;

import com.mojang.blaze3d.vulkan.VulkanBindGroupLayout;
import net.typho.vibrancy.ThreadLocals;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

import static org.lwjgl.vulkan.VK10.*;

@Mixin(VulkanBindGroupLayout.class)
public class VulkanBindGroupLayoutMixin {
    @ModifyConstant(
            method = "create",
            constant = @Constant(intValue = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT)
    )
    private static int create(int constant) {
        //noinspection ConstantValue
        if (ThreadLocals.vkGeometryShaderModule.get() != null) {
            return constant | VK_SHADER_STAGE_GEOMETRY_BIT;
        }

        return constant;
    }
}
