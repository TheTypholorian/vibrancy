package net.typho.vibrancy.mixin.render;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import net.caffeinemc.mods.sodium.client.gpu.device.context.GLDrawContext;
import net.typho.vibrancy.ext.DrawContextExt;
import org.joml.Matrix4fc;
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
    private int vibrancy$skyMatrixUniform;
    @Unique
    private int vibrancy$lightOffsetUniform;
    @Unique
    private int vibrancy$lightDirUniform;
    @Unique
    private int vibrancy$lightColorUniform;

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
        vibrancy$skyMatrixUniform = glGetUniformLocation(programId, "u_SkyMatrix");
        vibrancy$lightOffsetUniform = glGetUniformLocation(programId, "u_LightOffset");
        vibrancy$lightDirUniform = glGetUniformLocation(programId, "u_LightDir");
        vibrancy$lightColorUniform = glGetUniformLocation(programId, "u_LightColor");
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
    public void vibrancy$worldRegion(int offset, float worldX, float worldY, float worldZ, int regionX, int regionY, int regionZ) {
        glUniform3f(vibrancy$worldOffsetUniform, worldX, worldY, worldZ);
        glUniform3i(vibrancy$regionOffsetUniform, regionX, regionY, regionZ);
    }

    @Override
    public void vibrancy$skyMatrix(int offset, Matrix4fc matrix) {
        glUniformMatrix4fv(vibrancy$skyMatrixUniform, false, matrix.get(new float[16]));
    }

    @Override
    public void vibrancy$lightOffset(int offset, float x, float y, float z) {
        glUniform3f(vibrancy$lightOffsetUniform, x, y, z);
    }

    @Override
    public void vibrancy$skyMatrixLightDirColor(int offset, Matrix4fc matrix, float dirX, float dirY, float dirZ, float red, float green, float blue, float alpha) {
        glUniformMatrix4fv(vibrancy$skyMatrixUniform, false, matrix.get(new float[16]));
        glUniform3f(vibrancy$lightDirUniform, dirX, dirY, dirZ);
        glUniform4f(vibrancy$lightColorUniform, red, green, blue, alpha);
    }
}
