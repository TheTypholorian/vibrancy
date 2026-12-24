package net.typho.vibrancy.storage

import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.AddressMode
import com.mojang.blaze3d.textures.FilterMode
import com.mojang.blaze3d.textures.GpuSampler
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.minecraft.client.Minecraft
import net.minecraft.core.SectionPos
import net.minecraft.util.ARGB
import net.minecraft.world.level.chunk.LevelChunkSection
import net.typho.vibrancy.BlockLightType
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.Vibrancy.isVisible
import java.nio.ByteBuffer
import java.nio.ByteOrder

abstract class SubtleLightSection(
    @JvmField
    var section: RenderSection
) : AutoCloseable {
    companion object {
        const val SIZE = SectionPos.SECTION_SIZE + 2 // padding

        var count = 0
            private set
    }

    @JvmField
    val solidBatch = MultiDrawBatch.newBatch(ModelQuadFacing.COUNT * Vibrancy.solidPasses.size)
    @JvmField
    val translucentBatch = MultiDrawBatch.newBatch(ModelQuadFacing.COUNT * Vibrancy.solidPasses.size)
    @JvmField
    var collectDirty = true
    @JvmField
    var updateDirty = true

    // debug info
    @JvmField
    var numCollects = 0
    @JvmField
    var numUpdates = 0

    init {
        count++
    }

    override fun close() {
        count--
        solidBatch.delete()
    }

    fun collect() {
        solidBatch.clear()
        translucentBatch.clear()

        for (pass in Vibrancy.solidPasses) {
            val storage = section.region.getStorage(pass) ?: continue
            val pMeshData = storage.getDataPointer(section.sectionIndex)
            val mask = SectionRenderDataUnsafe.getSliceMask(pMeshData)

            if (mask != 0) {
                Vibrancy.addDrawCommands(solidBatch, pMeshData, mask)
            }
        }

        for (pass in Vibrancy.translucentPasses) {
            val storage = section.region.getStorage(pass) ?: continue
            val pMeshData = storage.getDataPointer(section.sectionIndex)
            val mask = SectionRenderDataUnsafe.getSliceMask(pMeshData)

            if (mask != 0) {
                Vibrancy.addDrawCommands(translucentBatch, pMeshData, mask)
            }
        }
    }

    protected abstract fun upload(data: ByteBuffer)

    fun update() {
        val level = Minecraft.getInstance().level!!
        val data = ByteBuffer.allocateDirect(SIZE * SIZE * SIZE * 4)
        data.order(ByteOrder.nativeOrder())

        val sections = Array<LevelChunkSection?>(27) { null }

        for (x in 0..2) {
            val xIndex = x * 9

            for (y in 0..2) {
                val yIndex = xIndex + y * 3

                for (z in 0..2) {
                    val pos = SectionPos.of(x - 1 + section.chunkX, y - 1 + section.chunkY, z - 1 + section.chunkZ)
                    val chunk = level.getChunk(pos.x, pos.z)
                    val index = chunk.getSectionIndexFromSectionY(pos.y)
                    sections[yIndex + z] = if (index >= 0 && index <= chunk.highestFilledSectionIndex) chunk.getSection(index) else null
                }
            }
        }

        repeat(SIZE) { x ->
            val xSectionIndex = ((x + 15) shr 4) * 9

            repeat(SIZE) { y ->
                val yIndex = x + y * SIZE
                val ySectionIndex = xSectionIndex + ((y + 15) shr 4) * 3

                repeat(SIZE) { z ->
                    val zSectionIndex = ySectionIndex + ((z + 15) shr 4)
                    val state = sections[zSectionIndex]?.getBlockState((x - 1) and 15, (y - 1) and 15, (z - 1) and 15)

                    BlockLightType.Subtle.registry[state]?.let { info ->
                        val index = (yIndex + z * SIZE * SIZE) * 4
                        data.put(index, ARGB.red(info.color).toByte())
                        data.put(index + 1, ARGB.green(info.color).toByte())
                        data.put(index + 2, ARGB.blue(info.color).toByte())
                        data.put(index + 3, 255.toByte())
                    }
                }
            }
        }

        upload(data)
    }

    protected abstract fun bind(pass: RenderPass, name: String, sampler: GpuSampler)

    fun render(pass: RenderPass, viewport: Viewport, context: DrawContext, translucent: Boolean /* TODO */): Boolean {
        if (!section.isVisible(viewport)) {
            return false
        }

        bind(pass, "u_LightTex", RenderSystem.getSamplerCache().getSampler(
            AddressMode.CLAMP_TO_EDGE,
            AddressMode.CLAMP_TO_EDGE,
            FilterMode.LINEAR,
            FilterMode.LINEAR,
            true
        ))

        (if (translucent) translucentBatch else solidBatch).draw(context)
        Vibrancy.drawCallsThisFrame++

        return true
    }
}