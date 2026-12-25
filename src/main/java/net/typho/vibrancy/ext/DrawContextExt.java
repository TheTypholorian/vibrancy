package net.typho.vibrancy.ext;

import org.joml.Matrix4fc;

public interface DrawContextExt {
    void vibrancy$camera(int offset, float x, float y, float z);

    void vibrancy$world(int offset, float worldX, float worldY, float worldZ);

    void vibrancy$region(int offset, int regionX, int regionY, int regionZ);

    void vibrancy$worldRegion(int offset, float worldX, float worldY, float worldZ, int regionX, int regionY, int regionZ);

    void vibrancy$skyMatrix(int offset, Matrix4fc matrix);

    void vibrancy$lightOffset(int offset, float x, float y, float z);

    void vibrancy$skyMatrixLightDirColor(int offset, Matrix4fc matrix, float dirX, float dirY, float dirZ, float red, float green, float blue, float alpha);
}
