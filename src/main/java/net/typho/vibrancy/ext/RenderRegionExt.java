package net.typho.vibrancy.ext;

import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.typho.vibrancy.storage.BlockLightStorage;

public interface RenderRegionExt {
    BlockLightStorage vibrancy$getBlockLightStorage();

    MultiDrawBatch vibrancy$getSkyLightShadowBatch(TerrainRenderPass pass);

    MultiDrawBatch vibrancy$getSkyLightBatch(TerrainRenderPass pass, int visMask, ChunkRenderList renderList);
}
