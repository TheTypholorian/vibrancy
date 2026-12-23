package net.typho.vibrancy.mixin.render;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import net.caffeinemc.mods.sodium.client.gpu.device.context.GLDrawContext;
import net.typho.vibrancy.ext.DrawContextExt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

@Mixin(GLDrawContext.class)
public class GLDrawContextMixin implements DrawContextExt {
    @Unique
    private int vibrancy$cameraPosUniform;
    @Unique
    private int vibrancy$worldOffsetUniform;
    @Unique
    private int vibrancy$regionOffsetUniform;
    @Unique
    private int vibrancy$faceUniform;

    @Inject(
            method = "setContext",
            at = @At("TAIL")
    )
    private void setContext(
            RenderPass pass,
            RenderPipeline pipeline,
            CallbackInfo ci,
            @Local(name = "programId") int programId
    ) {
        vibrancy$cameraPosUniform = glGetUniformLocation(programId, "u_CameraPos");
        vibrancy$worldOffsetUniform = glGetUniformLocation(programId, "u_WorldOffset");
        vibrancy$regionOffsetUniform = glGetUniformLocation(programId, "u_RegionOffset");
        vibrancy$faceUniform = glGetUniformLocation(programId, "u_Face");
    }

    @Override
    public void vibrancy$camera(int offset, float x, float y, float z) {
        glUniform3f(vibrancy$cameraPosUniform, x, y, z);
    }

    @Override
    public void vibrancy$world(int offset, float worldX, float worldY, float worldZ) {
        glUniform3f(vibrancy$worldOffsetUniform, worldX, worldY, worldZ);
    }

    @Override
    public void vibrancy$region(int offset, int regionX, int regionY, int regionZ) {
        glUniform3i(vibrancy$regionOffsetUniform, regionX, regionY, regionZ);
    }

    @Override
    public void vibrancy$face(int offset, int face) {
        glUniform1ui(vibrancy$faceUniform, face);
    }

    @Override
    public void vibrancy$worldRegion(int offset, float worldX, float worldY, float worldZ, int regionX, int regionY, int regionZ) {
        glUniform3f(vibrancy$worldOffsetUniform, worldX, worldY, worldZ);
        glUniform3i(vibrancy$regionOffsetUniform, regionX, regionY, regionZ);
    }

    @Override
    public void vibrancy$cameraFace(int offset, float x, float y, float z, int face) {
        glUniform3f(vibrancy$cameraPosUniform, x, y, z);
        glUniform1ui(vibrancy$faceUniform, face);
    }
}
