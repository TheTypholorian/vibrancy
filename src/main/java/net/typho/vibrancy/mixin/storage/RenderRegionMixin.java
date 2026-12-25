package net.typho.vibrancy.mixin.storage;

import net.caffeinemc.mods.sodium.client.gpu.arena.ArenaAggregator;
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.client.Minecraft;
import net.typho.vibrancy.Vibrancy;
import net.typho.vibrancy.ext.RenderRegionExt;
import net.typho.vibrancy.storage.BlockLightStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

@Mixin(RenderRegion.class)
public abstract class RenderRegionMixin implements RenderRegionExt {
    @Shadow
    public abstract SectionRenderDataStorage getStorage(TerrainRenderPass pass);

    @Shadow
    @Final
    private RenderSection[] sections;

    @Shadow
    public abstract int getChunkX();

    @Shadow
    public abstract int getChunkY();

    @Shadow
    public abstract int getChunkZ();

    @Unique
    private BlockLightStorage vibrancy$blockLightStorage;

    private static class SkyLightBatches {
        private final MultiDrawBatch batch = MultiDrawBatch.newBatch(ModelQuadFacing.COUNT * 256);
        private final MultiDrawBatch shadowBatch = MultiDrawBatch.newBatch(ModelQuadFacing.COUNT * 256);
        private int mask;
    }

    @Unique
    private final Map<TerrainRenderPass, SkyLightBatches> vibrancy$skyLightBatches = new HashMap<>();

    @Inject(
            method = "<init>",
            at = @At("CTOR_HEAD")
    )
    private void init(int x, int y, int z, ArenaAggregator arenaAggregator, CallbackInfo ci) {
        vibrancy$blockLightStorage = new BlockLightStorage((RenderRegion) (Object) this);
    }

    @Override
    public BlockLightStorage vibrancy$getBlockLightStorage() {
        return vibrancy$blockLightStorage;
    }

    @Inject(
            method = "clearAllCachedBatches",
            at = @At("TAIL")
    )
    private void clearAllCachedBatches(CallbackInfo ci) {
        vibrancy$skyLightBatches.values().forEach(batches -> {
            batches.batch.clear();
            batches.shadowBatch.clear();
        });
    }

    @Inject(
            method = {"onGeometryBufferChange", "onGeometrySegmentChange"},
            at = @At("TAIL")
    )
    private void onGeometryBufferChange(CallbackInfo ci) {
        vibrancy$blockLightStorage.recollectAll();
    }

    @Inject(
            method = "clearCachedBatchFor",
            at = @At("TAIL")
    )
    private void clearCachedBatchFor(TerrainRenderPass pass, CallbackInfo ci) {
        var batch = vibrancy$skyLightBatches.get(pass);

        if (batch != null) {
            batch.batch.clear();
            batch.shadowBatch.clear();
            batch.mask = 0;
        }
    }

    @Inject(
            method = "delete",
            at = @At("TAIL")
    )
    private void delete(CallbackInfo ci) {
        vibrancy$blockLightStorage.close();
        vibrancy$skyLightBatches.values().forEach(batches -> {
            batches.batch.delete();
            batches.shadowBatch.delete();
        });
        vibrancy$skyLightBatches.clear();
    }

    @Override
    public MultiDrawBatch vibrancy$getSkyLightShadowBatch(TerrainRenderPass pass) {
        var batch = vibrancy$skyLightBatches.computeIfAbsent(pass, key -> new SkyLightBatches()).shadowBatch;

        if (batch.isFilled) {
            return batch;
        }

        batch.clear();
        batch.isFilled = true;

        SectionRenderDataStorage storage = getStorage(pass);

        if (storage == null) {
            return batch;
        }

        for (RenderSection section : sections) {
            if (section == null || section.isInvisible()) {
                continue;
            }

            long pMeshData = storage.getDataPointer(section.getSectionIndex());
            int mask = SectionRenderDataUnsafe.getSliceMask(pMeshData);

            if (mask != 0) {
                Vibrancy.addDrawCommands(batch, pMeshData, mask);
            }
        }

        return batch;
    }

    @Override
    public MultiDrawBatch vibrancy$getSkyLightBatch(TerrainRenderPass pass, int visMask, ChunkRenderList renderList) {
        var batches = vibrancy$skyLightBatches.computeIfAbsent(pass, key -> new SkyLightBatches());
        var batch = batches.batch;

        if (batches.mask == visMask && batch.isFilled) {
            return batch;
        }

        batch.clear();
        batch.isFilled = true;

        var iterator = renderList.sectionsWithGeometryIterator(false);

        if (iterator == null) {
            return batch;
        }

        var cameraPos = Minecraft.getInstance().gameRenderer.mainCamera().blockPosition();

        while (iterator.hasNext()) {
            int sectionIndex = iterator.nextByteAsInt();
            SectionRenderDataStorage storage = getStorage(pass);

            if (storage == null) {
                continue;
            }

            boolean useCulling = !(pass.isTranslucent() || pass.supportsFragmentDiscard());
            long pMeshData = storage.getDataPointer(sectionIndex);
            int mask = SectionRenderDataUnsafe.getSliceMask(pMeshData);

            if (useCulling) {
                mask &= visMask;
                mask &= DefaultChunkRenderer.getVisibleFaces(
                        cameraPos.getX(),
                        cameraPos.getY(),
                        cameraPos.getZ(),
                        getChunkX() + LocalSectionIndex.unpackX(sectionIndex),
                        getChunkY() + LocalSectionIndex.unpackY(sectionIndex),
                        getChunkZ() + LocalSectionIndex.unpackZ(sectionIndex)
                );
            }

            if (mask != 0) {
                Vibrancy.addDrawCommands(batch, pMeshData, mask);
            }
        }

        batches.mask = visMask;

        return batch;
    }

    @Inject(
            method = "addSection",
            at = @At("TAIL")
    )
    private void addSection(
            RenderSection section,
            CallbackInfo ci
    ) {
        Vibrancy.onSectionAdded(section);
    }
}
