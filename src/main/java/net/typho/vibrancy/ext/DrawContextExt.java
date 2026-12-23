package net.typho.vibrancy.ext;

public interface DrawContextExt {
    void vibrancy$camera(int offset, float x, float y, float z);

    void vibrancy$world(int offset, float worldX, float worldY, float worldZ);

    void vibrancy$region(int offset, int regionX, int regionY, int regionZ);

    void vibrancy$face(int offset, int face);

    void vibrancy$worldRegion(int offset, float worldX, float worldY, float worldZ, int regionX, int regionY, int regionZ);

    void vibrancy$cameraFace(int offset, float x, float y, float z, int face);
}
