package net.typho.vibrancy.storage

import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.opengl.GlConst.GL_ARRAY_BUFFER
import com.mojang.blaze3d.opengl.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.QuadInstance
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.blaze3d.vertex.VertexFormat
import net.caffeinemc.mods.sodium.api.memory.MemoryIntrinsics
import net.caffeinemc.mods.sodium.api.util.ColorABGR
import net.caffeinemc.mods.sodium.api.util.ColorARGB
import net.caffeinemc.mods.sodium.api.util.NormI8
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex
import net.caffeinemc.mods.sodium.mixin.core.GlBufferAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.SubmitNodeStorage
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.resources.model.geometry.BakedQuad
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.util.ColorRGBA
import net.minecraft.world.entity.Entity
import net.typho.vibrancy.mixin.collection.RenderSetupAccessor
import net.typho.vibrancy.mixin.collection.RenderTypeAccessor
import org.joml.Matrix3x2fc
import org.joml.Matrix4fc
import org.joml.Vector3fc
import org.lwjgl.opengl.GL15.GL_ELEMENT_ARRAY_BUFFER
import org.lwjgl.opengl.GL20.glEnableVertexAttribArray
import org.lwjgl.opengl.GL20.glVertexAttribPointer
import org.lwjgl.opengl.GL30.glGenVertexArrays
import org.lwjgl.opengl.GL30.glVertexAttribIPointer
import java.nio.ByteBuffer
import java.nio.ByteOrder

object EntityShadowBuffer : VertexConsumer {
    const val POSITION_BIT = 1 shl 0
    const val POSITION_OFFSET = 0

    const val COLOR_BIT = 1 shl 1
    const val COLOR_OFFSET = POSITION_OFFSET + 3 * Float.SIZE_BYTES

    const val TEXTURE_BIT = 1 shl 2
    const val TEXTURE_OFFSET = COLOR_OFFSET + Int.SIZE_BYTES

    const val NORMAL_BIT = 1 shl 3
    const val NORMAL_OFFSET = TEXTURE_OFFSET + 2 * Short.SIZE_BYTES

    const val FULLY_WRITTEN = POSITION_BIT or COLOR_BIT or TEXTURE_BIT or NORMAL_BIT
    const val STRIDE = NORMAL_OFFSET + Int.SIZE_BYTES

    // capacity (in quads) of the vertex and index buffers
    var quadCapacity = 0
        private set
    // bit mask of the written vertex attributes
    var writtenAttributes = 0
        private set
    // index (in bytes) that the current vertex is being written to the vertex buffer
    var index = 0
        private set

    val vertexArray = glGenVertexArrays()
    lateinit var indexBuffer: GpuBuffer
        private set
    lateinit var vertexBufferMap: GpuBuffer.MappedView
        private set
    var vertexBuffer: GpuBuffer = resize(4096)
        private set

    private val entities = mutableMapOf<Entity, RenderInfo>()
    private val blockEntities = mutableMapOf<BlockPos, RenderInfo>()

    data class RenderInfo(
        // keys are texture IDs
        @JvmField
        val batches: Map<Identifier, MultiDrawBatch>
    )

    fun getOrRender(entity: Entity): RenderInfo {
    }

    fun getOrRender(blockEntityPos: BlockPos): RenderInfo {
        return blockEntities.computeIfAbsent(blockEntityPos.immutable()) { pos ->
            val renderState = Minecraft.getInstance().gameRenderer.gameRenderState.levelRenderState.blockEntityRenderStates.first { it.blockPos == pos }

            val pose = PoseStack()
            pose.pushPose()
            pose.translate(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble()) // TODO fix floating point imprecision here

            val nodeStorage = SubmitNodeStorage()

            Minecraft.getInstance().blockEntityRenderDispatcher.submit(
                renderState,
                pose,
                nodeStorage,
                Minecraft.getInstance().gameRenderer.gameRenderState.levelRenderState.cameraRenderState
            )

            // clear things that shouldn't have shadows
            nodeStorage.submitsPerOrder.forEach { (order, collection) ->
                collection.flameSubmits.clear()
                collection.leashSubmits.clear()
                collection.particleGroupRenderers.clear()
                collection.shadowSubmits.clear()
                collection.nameTagSubmits.clear()
                collection.textSubmits.clear()
            }

            pose.popPose()

            TODO()
        }
    }

    class BufferSource : MultiBufferSource.BufferSource(null, null) {
        override fun getBuffer(renderType: RenderType): VertexConsumer {
        }

        override fun endLastBatch() {
        }

        override fun endBatch() {
        }

        override fun endBatch(type: RenderType) {
        }
    }

    override fun getBuffer(renderType: RenderType): VertexConsumer {
        if (renderType.mode() != VertexFormat.Mode.QUADS) {
            return NoOpVertexConsumer
        }

        val textures = ((renderType as RenderTypeAccessor).`vibrancy$state`() as RenderSetupAccessor).`vibrancy$textures`()
        val texture = (textures.values.singleOrNull() ?: textures["Sampler0"] ?: return NoOpVertexConsumer).location()
    }

    private fun resize(quadCapacity: Int): GpuBuffer {
        this.quadCapacity = quadCapacity

        val vertexBuffer = RenderSystem.getDevice().createBuffer(
            { "Entity shadow buffer" },
            GpuBuffer.USAGE_MAP_WRITE or GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_COPY_SRC or GpuBuffer.USAGE_VERTEX,
            quadCapacity.toLong() * 4 * STRIDE
        )
        indexBuffer = RenderSystem.getDevice().createBuffer(
            { "Entity shadow index buffer" },
            GpuBuffer.USAGE_INDEX,
            ByteBuffer.allocateDirect(quadCapacity * 6 * Int.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .apply {
                    var i = 0

                    repeat(quadCapacity) {
                        putInt(i)
                        putInt(i + 1)
                        putInt(i + 2)
                        putInt(i + 2)
                        putInt(i + 3)
                        putInt(i)
                        i += 4
                    }
                }
                .flip()
        )
        vertexBufferMap = RenderSystem.getDevice().createCommandEncoder().mapBuffer(EntityShadowBuffer.vertexBuffer, false, true)

        GlStateManager._glBindVertexArray(vertexArray)
        GlStateManager._glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, (indexBuffer as GlBufferAccessor).`sodium$getHandle`())
        GlStateManager._glBindBuffer(GL_ARRAY_BUFFER, (vertexBuffer as GlBufferAccessor).`sodium$getHandle`())

        for (binding in CompactChunkVertex.VERTEX_FORMAT.shaderBindings) {
            if (binding.isIntType) {
                glVertexAttribIPointer(binding.index, binding.count, binding.format, binding.stride, binding.pointer.toLong())
            } else {
                glVertexAttribPointer(binding.index, binding.count, binding.format, binding.isNormalized, binding.stride, binding.pointer.toLong())
            }

            glEnableVertexAttribArray(binding.index)
        }

        GlStateManager._glBindVertexArray(0)
        return vertexBuffer
    }

    @JvmStatic
    fun clear() {
        writtenAttributes = 0
        index = 0
    }

    private fun forceFinishVertex() {
        writtenAttributes = 0
        index += STRIDE

        if (index >= vertexBuffer.size()) {
            println("Resizing vibrancy entity shadow buffer to ${quadCapacity * 2} quads")
            indexBuffer.close()
            vertexBufferMap.close()
            val new = resize(quadCapacity * 2)
            RenderSystem.getDevice().createCommandEncoder().copyToBuffer(vertexBuffer.slice(), new.slice(0L, vertexBuffer.size()))
            vertexBuffer.close()
            vertexBuffer = new
        }
    }

    private fun finishVertex() {
        if (writtenAttributes != 0) {
            forceFinishVertex()
        }
    }

    private fun attribute(bit: Int) {
        if ((writtenAttributes and bit) != 0) {
            throw IllegalStateException("Duplicate vertex element $bit")
        }

        writtenAttributes = writtenAttributes or bit

        if (writtenAttributes == FULLY_WRITTEN) {
            finishVertex()
        }
    }

    override fun addVertex(
        x: Float,
        y: Float,
        z: Float
    ): VertexConsumer {
        finishVertex()
        attribute(POSITION_BIT)
        val buffer = vertexBufferMap.data()
        buffer.putFloat(index, x)
        buffer.putFloat(index + 4, y)
        buffer.putFloat(index + 8, z)
        return this
    }

    override fun addVertex(
        x: Float,
        y: Float,
        z: Float,
        color: Int,
        u: Float,
        v: Float,
        overlayCoords: Int,
        lightCoords: Int,
        nx: Float,
        ny: Float,
        nz: Float
    ) {
        finishVertex()

        val buffer = vertexBufferMap.data()
        buffer.putFloat(index, x)
        buffer.putFloat(index + 4, y)
        buffer.putFloat(index + 8, z)
        buffer.putInt(index + 12, color)
        buffer.putInt(index + 16, (u * 0xFFFF).toInt() or ((v * 0xFFFF).toInt() shl 16))
        buffer.putInt(index + 20, NormI8.pack(nx, ny, nz))

        forceFinishVertex()
    }

    override fun setColor(
        r: Int,
        g: Int,
        b: Int,
        a: Int
    ) = setColor(ColorABGR.pack(r, g, b, a))

    override fun setColor(
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) = setColor(ColorABGR.pack(r, g, b, a))

    override fun setColor(color: Int): VertexConsumer {
        attribute(COLOR_BIT)
        val buffer = vertexBufferMap.data()
        buffer.putInt(index + 12, ColorARGB.toABGR(color))
        return this
    }

    override fun setUv(u: Float, v: Float): VertexConsumer {
        attribute(COLOR_BIT)
        val buffer = vertexBufferMap.data()
        buffer.putInt(index + 16, (u * 0xFFFF).toInt() or ((v * 0xFFFF).toInt() shl 16))
        return this
    }

    override fun setUv1(u: Int, v: Int) = this

    override fun setUv2(u: Int, v: Int) = this

    override fun setNormal(
        x: Float,
        y: Float,
        z: Float
    ): VertexConsumer {
        attribute(NORMAL_BIT)
        val buffer = vertexBufferMap.data()
        buffer.putInt(index + 20, NormI8.pack(x, y, z))
        return this
    }

    override fun setLineWidth(width: Float) = this

    override fun setLight(packedLightCoords: Int) = this

    override fun setOverlay(packedOverlayCoords: Int) = this
}