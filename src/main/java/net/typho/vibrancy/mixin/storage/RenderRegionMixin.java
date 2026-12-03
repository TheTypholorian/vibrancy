package net.typho.vibrancy.mixin.storage;

import net.caffeinemc.mods.sodium.client.gl.arena.ArenaAggregator;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.typho.vibrancy.SkyLight;
import net.typho.vibrancy.Vibrancy;
import net.typho.vibrancy.mixin.collection.DefaultChunkRendererAccessor;
import net.typho.vibrancy.storage.BlockLightStorage;
import net.typho.vibrancy.ext.RenderRegionExt;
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
    @Unique
    private BlockLightStorage vibrancy$blockLightStorage;

    @Unique
    private MultiDrawBatch vibrancy$skyLightShadowBatch;
    @Unique
    private MultiDrawBatch vibrancy$skyLightBatch;
    @Unique
    private int vibrancy$skyLightBatchMask;

    @Inject(
            method = "<init>",
            at = @At("CTOR_HEAD")
    )
    private void init(int x, int y, int z, ArenaAggregator arenaAggregator, CallbackInfo ci) {
        vibrancy$blockLightStorage = new BlockLightStorage((RenderRegion) (Object) this);
        vibrancy$skyLightShadowBatch = new MultiDrawBatch(SkyLight.solidPasses.size() * ModelQuadFacing.COUNT * 256);
        vibrancy$skyLightBatch = new MultiDrawBatch(SkyLight.solidPasses.size() * ModelQuadFacing.COUNT * 256);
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
    }

    @Inject(
            method = "clearCachedBatchFor",
            at = @At("TAIL")
    )
    private void clearCachedBatchFor(TerrainRenderPass pass, CallbackInfo ci) {
        if (SkyLight.solidPasses.contains(pass)) {
            vibrancy$skyLightShadowBatch.clear();
            vibrancy$skyLightBatch.clear();
        }
    }

    @Inject(
            method = "delete(Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;)V",
            at = @At("TAIL")
    )
    private void delete(CallbackInfo ci) {
        vibrancy$blockLightStorage.close();
        vibrancy$skyLightShadowBatch.delete();
        vibrancy$skyLightBatch.delete();
    }

    @Inject(
            method = {"onGeometryBufferChange", "onGeometrySegmentChange"},
            at = @At("TAIL")
    )
    private void onGeometryBufferChange(CallbackInfo ci) {
        vibrancy$blockLightStorage.clearAllCachedBatches();
        vibrancy$skyLightShadowBatch.clear();
        vibrancy$skyLightBatch.clear();
    }

    @Inject(
            method = {"onIndexBufferChange", "onIndexSegmentChange"},
            at = @At("TAIL")
    )
    private void onIndexBufferChange(CallbackInfo ci) {
        vibrancy$blockLightStorage.clearCachedBatchFor(DefaultTerrainRenderPasses.TRANSLUCENT);
        // TODO clear sky light batches
    }

    @Override
    public MultiDrawBatch vibrancy$getSkyLightShadowBatch(boolean translucent) {
        if (translucent) {
            throw new UnsupportedOperationException();
        }

        if (vibrancy$skyLightShadowBatch.isFilled) {
            return vibrancy$skyLightShadowBatch;
        }

        vibrancy$skyLightShadowBatch.isFilled = true;

        for (TerrainRenderPass pass : SkyLight.solidPasses) {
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
                    DefaultChunkRendererAccessor.vibrancy$addSharedIndexedDrawCommands(vibrancy$skyLightShadowBatch, pMeshData, mask);
                }
            }
        }

        return vibrancy$skyLightShadowBatch;
    }

    @Override
    public MultiDrawBatch vibrancy$getSkyLightBatch(boolean translucent, int visMask) {
        if (translucent) {
            throw new UnsupportedOperationException();
        }

        if (vibrancy$skyLightBatchMask == visMask && vibrancy$skyLightBatch.isFilled) {
            return vibrancy$skyLightBatch;
        }

        vibrancy$skyLightBatch.isFilled = true;

        BlockPos cameraPos = Minecraft.getInstance().gameRenderer.getMainCamera().blockPosition();

        for (TerrainRenderPass pass : SkyLight.solidPasses) {
            SectionRenderDataStorage storage = getStorage(pass);

            if (storage == null) {
                continue;
            }

            boolean useCulling = !(pass.isTranslucent() || pass.supportsFragmentDiscard());

            for (RenderSection section : sections) {
                if (section == null || section.isInvisible()) {
                    continue;
                }

                long pMeshData = storage.getDataPointer(section.getSectionIndex());
                int mask = SectionRenderDataUnsafe.getSliceMask(pMeshData);

                if (useCulling) {
                    mask &= visMask;
                    mask &= DefaultChunkRenderer.getVisibleFaces(cameraPos.getX(), cameraPos.getY(), cameraPos.getZ(), section.getChunkX(), section.getChunkY(), section.getChunkZ());
                }

                if (mask != 0) {
                    DefaultChunkRendererAccessor.vibrancy$addSharedIndexedDrawCommands(vibrancy$skyLightBatch, pMeshData, mask);
                }
            }
        }

        vibrancy$skyLightBatchMask = visMask;
        return vibrancy$skyLightBatch;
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
