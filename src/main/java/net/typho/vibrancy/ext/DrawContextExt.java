package net.typho.vibrancy.ext;

public interface DrawContextExt {
    void vibrancy$updateCamera(float x, float y, float z);

    void vibrancy$updateWorldRegionAfterCamera(
            float worldX, float worldY, float worldZ,
            int regionX, int regionY, int regionZ
    );

    void vibrancy$updateWorld(
            float worldX, float worldY, float worldZ
    );

    void vibrancy$updateRegion(
            int regionX, int regionY, int regionZ
    );

    void vibrancy$updateFaceAfterCamera(
            int face
    );

    void vibrancy$updateFaceAfterRegion(
            int face
    );
}
