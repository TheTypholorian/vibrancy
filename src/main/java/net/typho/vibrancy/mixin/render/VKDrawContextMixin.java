package net.typho.vibrancy.mixin.render;

import net.caffeinemc.mods.sodium.client.gpu.device.context.VKDrawContext;
import net.typho.vibrancy.ext.DrawContextExt;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import static org.lwjgl.system.MemoryUtil.*;
import static org.lwjgl.vulkan.VK10.VK_SHADER_STAGE_ALL;
import static org.lwjgl.vulkan.VK10.nvkCmdPushConstants;

@Mixin(VKDrawContext.class)
public class VKDrawContextMixin implements DrawContextExt {
    @Shadow
    protected VkCommandBuffer cmdBuf;
    @Shadow
    protected long layout;

    @Override
    public void vibrancy$camera(int offset, float x, float y, float z) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long memory = stack.nmalloc(12);
            memPutFloat(memory, x);
            memPutFloat(memory + 4L, y);
            memPutFloat(memory + 8L, z);
            nvkCmdPushConstants(cmdBuf, layout, VK_SHADER_STAGE_ALL, offset, 12, memory);
        }
    }

    @Override
    public void vibrancy$world(int offset, float worldX, float worldY, float worldZ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long memory = stack.nmalloc(12);
            memPutFloat(memory, worldX);
            memPutFloat(memory + 4L, worldY);
            memPutFloat(memory + 8L, worldZ);
            nvkCmdPushConstants(cmdBuf, layout, VK_SHADER_STAGE_ALL, offset, 12, memory);
        }
    }

    @Override
    public void vibrancy$region(int offset, int regionX, int regionY, int regionZ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long memory = stack.nmalloc(12);
            memPutInt(memory, regionX);
            memPutInt(memory + 4L, regionY);
            memPutInt(memory + 8L, regionZ);
            nvkCmdPushConstants(cmdBuf, layout, VK_SHADER_STAGE_ALL, offset, 12, memory);
        }
    }

    @Override
    public void vibrancy$worldRegion(int offset, float worldX, float worldY, float worldZ, int regionX, int regionY, int regionZ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long memory = stack.nmalloc(28);
            memPutFloat(memory, worldX);
            memPutFloat(memory + 4L, worldY);
            memPutFloat(memory + 8L, worldZ);
            memPutInt(memory + 16L, regionX);
            memPutInt(memory + 20L, regionY);
            memPutInt(memory + 24L, regionZ);
            nvkCmdPushConstants(cmdBuf, layout, VK_SHADER_STAGE_ALL, offset, 28, memory);
        }
    }

    @Override
    public void vibrancy$skyMatrix(int offset, Matrix4fc matrix) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long memory = stack.nmalloc(64);
            matrix.get(memByteBuffer(memory, 64));
            nvkCmdPushConstants(cmdBuf, layout, VK_SHADER_STAGE_ALL, offset, 64, memory);
        }
    }

    @Override
    public void vibrancy$lightOffset(int offset, float x, float y, float z) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long memory = stack.nmalloc(12);
            memPutFloat(memory, x);
            memPutFloat(memory + 4L, y);
            memPutFloat(memory + 8L, z);
            nvkCmdPushConstants(cmdBuf, layout, VK_SHADER_STAGE_ALL, offset, 12, memory);
        }
    }

    @Override
    public void vibrancy$skyMatrixLightDirColor(int offset, Matrix4fc matrix, float dirX, float dirY, float dirZ, float red, float green, float blue, float alpha) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long memory = stack.nmalloc(96);
            matrix.get(memByteBuffer(memory, 64));
            memPutFloat(memory + 64L, dirX);
            memPutFloat(memory + 68L, dirY);
            memPutFloat(memory + 72L, dirZ);
            memPutFloat(memory + 80L, red);
            memPutFloat(memory + 84L, green);
            memPutFloat(memory + 88L, blue);
            memPutFloat(memory + 92L, alpha);
            nvkCmdPushConstants(cmdBuf, layout, VK_SHADER_STAGE_ALL, offset, 96, memory);
        }
    }
}
