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
import org.lwjgl.opengl.GL30.glUniform1ui
import org.lwjgl.opengl.GL32.nglMultiDrawElementsBaseVertex
import org.lwjgl.system.Pointer
import java.util.function.Consumer

interface MultiSectionRenderer : AutoCloseable {
    override fun close()

    fun initialize(sections: List<RenderSection>, numPasses: Int)

    fun uploadSection(x: Int, y: Int, z: Int, upload: Consumer<MultiDrawBatch>)

    fun render(pass: RenderPass, offset: BlockPos, instanceCount: Int)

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

        override fun render(pass: RenderPass, offset: BlockPos, instanceCount: Int) {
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

            if (instanceCount == 1) {
                for (batch in batches.values) {
                    glUniform3i(
                        offsetLocation,
                        region.originX - offset.x,
                        region.originY - offset.y,
                        region.originZ - offset.z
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
            } else {
                val instanceLocation = glGetUniformLocation(encoder.`vibrancy$lastProgram`().programId, "u_InstanceID") // TODO

                for (batch in batches.values) {
                    glUniform3i(
                        offsetLocation,
                        region.originX - offset.x,
                        region.originY - offset.y,
                        region.originZ - offset.z
                    )

                    repeat(instanceLocation) {
                        glUniform1ui(instanceLocation, it)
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
        var lastOffset: BlockPos? = null
            private set
        var lastInstanceCount = 1
            private set

        override fun close() {
            batch?.close()
            batch = null
            tempBatch?.delete()
            tempBatch = null
            offsetBuffer?.close()
            offsetBuffer = null
        }

        override fun initialize(
            sections: List<RenderSection>,
            numPasses: Int
        ) {
            close()
            batch = MultiDrawIndirectBatch(sections.size * numPasses * ModelQuadFacing.COUNT)
            tempBatch = MultiDrawBatch(numPasses * ModelQuadFacing.COUNT)
            offsetBuffer = RenderSystem.getDevice().createBuffer(
                null,
                GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_UNIFORM,
            )
        }

        override fun uploadSection(
            x: Int,
            y: Int,
            z: Int,
            upload: Consumer<MultiDrawBatch>
        ) {
            val batch = batch!!
            val tempBatch = tempBatch!!
            upload.accept(tempBatch)

            var pElementPointer = tempBatch.pElementPointer
            var pElementCount = tempBatch.pElementCount
            var pBaseVertex = tempBatch.pBaseVertex

            repeat(tempBatch.size) {
                batch.put(
                    MemoryIntrinsics.getInt(pElementCount),
                    lastInstanceCount,
                    MemoryIntrinsics.getAddress(pElementPointer).toInt(),
                    MemoryIntrinsics.getInt(pBaseVertex),
                    0
                )

                pElementPointer += Pointer.POINTER_SIZE
                pElementCount += 4
                pBaseVertex += 4
            }

            tempBatch.delete()
        }

        override fun render(
            pass: RenderPass,
            offset: BlockPos,
            instanceCount: Int
        ) {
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

            if (lastOffset != offset) {
                lastOffset = offset
            }

            if (lastInstanceCount != instanceCount) {
                var ptr = batch.ptr

                repeat(batch.size) {
                    MultiDrawIndirectBatch.setInstanceCount(ptr, instanceCount)
                    ptr += 20
                }

                lastInstanceCount = instanceCount
            }

            for (batch in batch.values) {
                glUniform3i(
                    offsetLocation,
                    region.originX - offset.x,
                    region.originY - offset.y,
                    region.originZ - offset.z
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