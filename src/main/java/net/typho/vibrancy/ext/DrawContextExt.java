package net.typho.vibrancy.ext;

public interface DrawContextExt {
    void vibrancy$updateCamera(float x, float y, float z);

    void vibrancy$updateFace(
            int face
    );

    void vibrancy$updateCameraAfterFace(float x, float y, float z);

    void vibrancy$updateWorldRegionAfterCamera(
            float worldX, float worldY, float worldZ,
            int regionX, int regionY, int regionZ
    );

    void vibrancy$updateWorld(
            float worldX, float worldY, float worldZ
    );

    void vibrancy$updateRegionAfterFace(
            int regionX, int regionY, int regionZ
    );
}
