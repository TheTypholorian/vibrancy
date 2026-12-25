package net.typho.vibrancy.ext;

import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.typho.vibrancy.storage.BlockLightStorage;

public interface RenderRegionExt {
    BlockLightStorage vibrancy$getBlockLightStorage();

    MultiDrawBatch vibrancy$getSkyLightShadowBatch(boolean translucent);

    MultiDrawBatch vibrancy$getSkyLightBatch(boolean translucent, int visMask, ChunkRenderList renderList);
}
