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
import net.minecraft.core.BlockPos;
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
    @Unique
    private MultiDrawBatch vibrancy$skyLightShadowBatch;
    @Unique
    private MultiDrawBatch vibrancy$skyLightBatch;
    @Unique
    private MultiDrawBatch vibrancy$skyLightTranslucentShadowBatch;
    @Unique
    private MultiDrawBatch vibrancy$skyLightTranslucentBatch;
    @Unique
    private int vibrancy$skyLightBatchMask;
    @Unique
    private int vibrancy$skyLightTranslucentBatchMask;

    @Inject(
            method = "<init>",
            at = @At("CTOR_HEAD")
    )
    private void init(int x, int y, int z, ArenaAggregator arenaAggregator, CallbackInfo ci) {
        vibrancy$blockLightStorage = new BlockLightStorage((RenderRegion) (Object) this);
        vibrancy$skyLightShadowBatch = MultiDrawBatch.newBatch(Vibrancy.solidPasses.size() * ModelQuadFacing.COUNT * 256);
        vibrancy$skyLightBatch = MultiDrawBatch.newBatch(Vibrancy.solidPasses.size() * ModelQuadFacing.COUNT * 256);
        vibrancy$skyLightTranslucentShadowBatch = MultiDrawBatch.newBatch(Vibrancy.translucentPasses.size() * ModelQuadFacing.COUNT * 256);
        vibrancy$skyLightTranslucentBatch = MultiDrawBatch.newBatch(Vibrancy.translucentPasses.size() * ModelQuadFacing.COUNT * 256);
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
        vibrancy$skyLightShadowBatch.clear();
        vibrancy$skyLightBatch.clear();
        vibrancy$skyLightTranslucentShadowBatch.clear();
        vibrancy$skyLightTranslucentBatch.clear();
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
        if (Vibrancy.solidPasses.contains(pass)) {
            vibrancy$skyLightShadowBatch.clear();
            vibrancy$skyLightBatch.clear();
        } else if (Vibrancy.translucentPasses.contains(pass)) {
            vibrancy$skyLightTranslucentShadowBatch.clear();
            vibrancy$skyLightTranslucentBatch.clear();
        }
    }

    @Inject(
            method = "delete",
            at = @At("TAIL")
    )
    private void delete(CallbackInfo ci) {
        vibrancy$blockLightStorage.close();
        vibrancy$skyLightShadowBatch.delete();
        vibrancy$skyLightBatch.delete();
        vibrancy$skyLightTranslucentShadowBatch.delete();
        vibrancy$skyLightTranslucentBatch.delete();
    }

    @Override
    public MultiDrawBatch vibrancy$getSkyLightShadowBatch(boolean translucent) {
        var batch = translucent ? vibrancy$skyLightTranslucentShadowBatch : vibrancy$skyLightShadowBatch;

        if (batch.isFilled) {
            return batch;
        }

        batch.clear();
        batch.isFilled = true;

        for (TerrainRenderPass pass : (translucent ? Vibrancy.translucentPasses : Vibrancy.solidPasses)) {
            SectionRenderDataStorage storage = getStorage(pass);

            if (storage == null) {
                continue;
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
        }

        return batch;
    }

    @Override
    public MultiDrawBatch vibrancy$getSkyLightBatch(boolean translucent, int visMask, ChunkRenderList renderList) {
        var batch = translucent ? vibrancy$skyLightTranslucentBatch : vibrancy$skyLightBatch;

        if ((translucent ? vibrancy$skyLightTranslucentBatchMask : vibrancy$skyLightBatchMask) == visMask && batch.isFilled) {
            return batch;
        }

        batch.clear();
        batch.isFilled = true;

        var iterator = renderList.sectionsWithGeometryIterator(false);

        if (iterator == null) {
            return batch;
        }

        var passes = translucent ? Vibrancy.translucentPasses : Vibrancy.solidPasses;
        var cameraPos = Minecraft.getInstance().gameRenderer.mainCamera().blockPosition();

        while (iterator.hasNext()) {
            int sectionIndex = iterator.nextByteAsInt();

            for (TerrainRenderPass pass : passes) {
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
        }

        if (translucent) {
            vibrancy$skyLightTranslucentBatchMask = visMask;
        } else {
            vibrancy$skyLightBatchMask = visMask;
        }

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
