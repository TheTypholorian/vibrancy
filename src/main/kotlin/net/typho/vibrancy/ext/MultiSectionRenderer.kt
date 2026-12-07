package net.typho.vibrancy.ext

import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.opengl.GlRenderPass
import com.mojang.blaze3d.opengl.GlStateManager
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import net.caffeinemc.mods.sodium.api.memory.MemoryIntrinsics
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlIndexType
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion
import net.minecraft.core.BlockPos
import net.typho.vibrancy.mixin.render.GlCommandEncoderAccessor
import net.typho.vibrancy.mixin.render.GlRenderPassAccessor
import net.typho.vibrancy.mixin.render.GlVertexArrayTessellationAccessor
import net.typho.vibrancy.mixin.render.RenderPassAccessor
import org.lwjgl.opengl.GL11.GL_TRIANGLES
import org.lwjgl.opengl.GL20.glGetUniformLocation
import org.lwjgl.opengl.GL20.glUniform3i
import org.lwjgl.opengl.GL32.nglMultiDrawElementsBaseVertex
import org.lwjgl.system.Pointer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.function.Consumer

interface MultiSectionRenderer : AutoCloseable {
    override fun close()

    fun initialize(sections: List<RenderSection>, numPasses: Int)

    fun uploadSection(x: Int, y: Int, z: Int, upload: Consumer<MultiDrawBatch>)

    fun render(pass: RenderPass, origin: BlockPos)

    class MultiDraw(
        @JvmField
        val region: RenderRegion
    ) : MultiSectionRenderer {
        @JvmField
        val batches = mutableMapOf<RenderRegion, MultiDrawBatch>()

        override fun close() {
            batches.values.forEach { it.delete() }
            batches.clear()
        }

        override fun initialize(sections: List<RenderSection>, numPasses: Int) {
            close()

            val regions = mutableMapOf<RenderRegion, MutableList<RenderSection>>()
            sections.forEach { regions.computeIfAbsent(it.region) { mutableListOf() }.add(it) }
            regions.mapValuesTo(batches) { MultiDrawBatch(it.value.size * numPasses * ModelQuadFacing.COUNT) }
        }

        override fun uploadSection(x: Int, y: Int, z: Int, upload: Consumer<MultiDrawBatch>) {
            val rx = x shr RenderRegion.REGION_WIDTH_SH
            val ry = y shr RenderRegion.REGION_HEIGHT_SH
            val rz = z shr RenderRegion.REGION_LENGTH_SH

            val batch = batches.entries.first { it.key.x == rx && it.key.y == ry && it.key.z == rz }
            upload.accept(batch.value)
        }

        override fun render(pass: RenderPass, origin: BlockPos) {
            if (batches.isEmpty()) {
                return
            }

            val resources = region.resources ?: return
            val tessellation = resources.tessellation ?: return
            tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?
            GlStateManager._glBindVertexArray(tessellation.`vibrancy$array`().handle())

            pass as RenderPassAccessor
            val backend = pass.`vibrancy$backend`()
            backend as GlRenderPass
            backend as GlRenderPassAccessor
            val encoder = backend.`vibrancy$encoder`()
            encoder as GlCommandEncoderAccessor

            val offsetLocation = glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_RegionOffset") // TODO

            for (batch in batches.values) {
                glUniform3i(
                    offsetLocation,
                    region.originX - origin.x,
                    region.originY - origin.y,
                    region.originZ - origin.z
                )
                nglMultiDrawElementsBaseVertex(
                    GL_TRIANGLES,
                    batch.pElementCount,
                    GlIndexType.UNSIGNED_INT.formatId,
                    batch.pElementPointer,
                    batch.size,
                    batch.pBaseVertex
                )
            }
        }
    }

    class Indirect(
        @JvmField
        val region: RenderRegion
    ) : MultiSectionRenderer {
        var batch: MultiDrawIndirectBatch? = null
            private set
        var tempBatch: MultiDrawBatch? = null
            private set
        var offsetBuffer: GpuBuffer? = null
            private set
        var sections: List<RenderSection>? = null
            private set
        var sectionIndex = 0
            private set
        var lastOrigin: BlockPos? = null
            private set

        override fun close() {
            batch?.close()
            batch = null
            tempBatch?.delete()
            tempBatch = null
            offsetBuffer?.close()
            offsetBuffer = null
            sections = null
            sectionIndex = 0
        }

        override fun initialize(
            sections: List<RenderSection>,
            numPasses: Int
        ) {
            close()
            this.sections = sections

            if (sections.isEmpty()) {
                return
            }

            batch = MultiDrawIndirectBatch(sections.size * numPasses * ModelQuadFacing.COUNT)
            tempBatch = MultiDrawBatch(numPasses * ModelQuadFacing.COUNT)
            offsetBuffer = RenderSystem.getDevice().createBuffer(
                null,
                GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_UNIFORM,
                (sections.size * numPasses * ModelQuadFacing.COUNT * 4 * Int.SIZE_BYTES).toLong()
            )
            sectionIndex = 0
        }

        override fun uploadSection(
            x: Int,
            y: Int,
            z: Int,
            upload: Consumer<MultiDrawBatch>
        ) {
            val sections = sections!!

            if (sections.isEmpty()) {
                return
            }

            val batch = batch!!
            val tempBatch = tempBatch!!
            upload.accept(tempBatch)

            var pElementPointer = tempBatch.pElementPointer
            var pElementCount = tempBatch.pElementCount
            var pBaseVertex = tempBatch.pBaseVertex

            repeat(tempBatch.size) {
                batch.put(
                    MemoryIntrinsics.getInt(pElementCount),
                    1,
                    MemoryIntrinsics.getAddress(pElementPointer).toInt(),
                    MemoryIntrinsics.getInt(pBaseVertex),
                    sectionIndex
                )

                pElementPointer += Pointer.POINTER_SIZE
                pElementCount += 4
                pBaseVertex += 4
            }

            tempBatch.delete()
            sectionIndex++
        }

        override fun render(
            pass: RenderPass,
            origin: BlockPos
        ) {
            val sections = sections!!

            if (sections.isEmpty()) {
                return
            }

            val batch = batch!!

            if (batch.isEmpty()) {
                return
            }

            val resources = region.resources ?: return
            val tessellation = resources.tessellation ?: return
            tessellation as GlVertexArrayTessellationAccessor // TODO custom tessellation instances?
            GlStateManager._glBindVertexArray(tessellation.`vibrancy$array`().handle())

            pass as RenderPassAccessor
            val backend = pass.`vibrancy$backend`()
            backend as GlRenderPass
            backend as GlRenderPassAccessor
            val encoder = backend.`vibrancy$encoder`()
            encoder as GlCommandEncoderAccessor

            if (lastOrigin != origin) {
                lastOrigin = origin

                val buffer = ByteBuffer.allocateDirect(sections.size * 4 * Int.SIZE_BYTES)
                    .order(ByteOrder.nativeOrder())

                for (section in sections) {
                    buffer.putInt(section.region.originX - origin.x)
                    buffer.putInt(section.region.originY - origin.y)
                    buffer.putInt(section.region.originZ - origin.z)
                }
            }

            for (batch in batch.values) {
                glUniform3i(
                    offsetLocation,
                    region.originX - origin.x,
                    region.originY - origin.y,
                    region.originZ - origin.z
                )
                nglMultiDrawElementsBaseVertex(
                    GL_TRIANGLES,
                    batch.pElementCount,
                    GlIndexType.UNSIGNED_INT.formatId,
                    batch.pElementPointer,
                    batch.size,
                    batch.pBaseVertex
                )
            }
        }
    }
}