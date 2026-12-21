package net.typho.vibrancy.storage

import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.opengl.GlConst
import com.mojang.blaze3d.opengl.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.*
import net.caffeinemc.mods.sodium.api.memory.MemoryIntrinsics
import net.caffeinemc.mods.sodium.api.util.ColorABGR
import net.caffeinemc.mods.sodium.api.util.ColorARGB
import net.caffeinemc.mods.sodium.api.util.NormI8
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter
import net.caffeinemc.mods.sodium.api.vertex.serializer.VertexSerializerRegistry
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.caffeinemc.mods.sodium.mixin.core.GlBufferAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.OutlineBufferSource
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.SubmitNodeStorage
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.Entity
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.Vibrancy.isVisible
import net.typho.vibrancy.mixin.collection.RenderRegionAccessor
import net.typho.vibrancy.mixin.collection.RenderSetupAccessor
import net.typho.vibrancy.mixin.collection.RenderTypeAccessor
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER
import org.lwjgl.opengl.GL15.GL_ELEMENT_ARRAY_BUFFER
import org.lwjgl.opengl.GL20.glEnableVertexAttribArray
import org.lwjgl.opengl.GL20.glVertexAttribPointer
import org.lwjgl.opengl.GL30.glGenVertexArrays
import org.lwjgl.opengl.GL30.glVertexAttribIPointer
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

object EntityShadowBuffer : MultiBufferSourceButBetter() {
    const val POSITION_BIT = 1 shl 0
    const val POSITION_OFFSET = 0
    const val POSITION_SIZE = 3 * Float.SIZE_BYTES

    const val TEXTURE_BIT = 1 shl 1
    const val TEXTURE_OFFSET = POSITION_OFFSET + POSITION_SIZE
    const val TEXTURE_SIZE = 2 * Float.SIZE_BYTES

    const val COLOR_BIT = 1 shl 2
    const val COLOR_OFFSET = TEXTURE_OFFSET + TEXTURE_SIZE
    const val COLOR_SIZE = Int.SIZE_BYTES

    const val NORMAL_BIT = 1 shl 3
    const val NORMAL_OFFSET = COLOR_OFFSET + COLOR_SIZE
    const val NORMAL_SIZE = Int.SIZE_BYTES

    const val FULLY_WRITTEN = POSITION_BIT or TEXTURE_BIT or COLOR_BIT or NORMAL_BIT
    const val STRIDE = NORMAL_OFFSET + NORMAL_SIZE

    // capacity (in quads) of the vertex and index buffers
    var quadCapacity = 0
        private set
    // index (in bytes) that the current vertex is being written to the vertex buffer
    var index = 0
        private set
    // incremented each time a vertex consumer is created to ensure that old consumers aren't re-used
    var drawId = 0
        private set

    @JvmField
    val vertexArray = glGenVertexArrays()
    lateinit var indexBuffer: GpuBuffer
        private set
    lateinit var vertexBufferMap: GpuBuffer.MappedView
        private set
    var vertexBuffer: GpuBuffer = resize(512)
        private set
    @JvmField
    val storage = SubmitNodeStorage()
    @JvmField
    val featureRenderDispatcher = FeatureRenderDispatcher(
        storage,
        Minecraft.getInstance().modelManager,
        this,
        Minecraft.getInstance().atlasManager,
        Outline,
        this,
        Minecraft.getInstance().font,
        Minecraft.getInstance().gameRenderer.gameRenderState
    )
    var currentDraw: MutableMap<Identifier, MutableList<DrawRange>>? = null
        private set

    private val entities = mutableMapOf<Entity, RenderInfo?>()
    private val blockEntities = mutableMapOf<BlockPos, RenderInfo?>()

    private fun ensureCapacity(bytes: Int) {
        if (bytes >= vertexBuffer.size()) {
            val quads = bytes / STRIDE / 4
            val newSize = (quadCapacity * 2).coerceAtLeast(quads)
            println("Resizing vibrancy entity shadow buffer to $newSize quads")
            indexBuffer.close()
            vertexBufferMap.close()
            val old = vertexBuffer
            resize(newSize)
            RenderSystem.getDevice().createCommandEncoder().copyToBuffer(old.slice(), vertexBuffer.slice(0L, old.size()))
            old.close()
        }
    }

    object Outline : OutlineBufferSource() {
        override fun getBuffer(renderType: RenderType): VertexConsumer {
            return this@EntityShadowBuffer.getBuffer(renderType)
        }

        override fun setColor(color: Int) {
        }

        override fun endOutlineBatch() {
        }
    }

    data class DrawRange(
        @JvmField
        val drawId: Int,
        @JvmField
        val fillInColor: Boolean,
        @JvmField
        val calculateNormals: Boolean,
        @JvmField
        val vertexOffset: Int = index / STRIDE,
        @JvmField
        var vertexCount: Int = 0
    ) : VertexConsumer, VertexBufferWriter {
        // if there are vertex attributes that need flushing
        var isWritingVertex = false
            private set
        // vertex count inside the current quad (0-3)
        var vertexCounter = 0
            private set

        fun checkIfOverlapped() {
            if (EntityShadowBuffer.drawId != drawId) {
                throw IllegalStateException("Entity shadow vertex consumer was used after a new one was created")
            }
        }

        fun finishVertex() {
            if (isWritingVertex) {
                finishVertex0()
            }
        }

        override fun push(
            stack: MemoryStack,
            ptr: Long,
            count: Int,
            format: VertexFormat
        ) {
            val endIndex = index + count * STRIDE
            ensureCapacity(endIndex)
            VertexSerializerRegistry.instance()
                .get(format, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL)
                .serialize(ptr, MemoryUtil.memAddress(vertexBufferMap.data(), index), count)

            vertexCounter = (vertexCounter + count) % 4
            index = endIndex
            isWritingVertex = false
            vertexCount += count
        }

        private fun finishVertex0() {
            checkIfOverlapped()

            if (fillInColor) {
                vertexBufferMap.data().putInt(index - STRIDE + COLOR_OFFSET, 0xFFFFFFFF.toInt())
            }

            if (calculateNormals && vertexCounter == 3) {
                val data = vertexBufferMap.data()

                val x0 = data.getFloat(index - STRIDE * 3 + POSITION_OFFSET)
                val y0 = data.getFloat(index - STRIDE * 3 + POSITION_OFFSET + 4)
                val z0 = data.getFloat(index - STRIDE * 3 + POSITION_OFFSET + 8)

                val x1 = data.getFloat(index - STRIDE * 2 + POSITION_OFFSET)
                val y1 = data.getFloat(index - STRIDE * 2 + POSITION_OFFSET + 4)
                val z1 = data.getFloat(index - STRIDE * 2 + POSITION_OFFSET + 8)

                val x2 = data.getFloat(index - STRIDE + POSITION_OFFSET)
                val y2 = data.getFloat(index - STRIDE + POSITION_OFFSET + 4)
                val z2 = data.getFloat(index - STRIDE + POSITION_OFFSET + 8)

                val nx = (y1 - y0) * (z2 - z0) - (z1 - z0) * (y2 - y0)
                val ny = (z1 - z0) * (x2 - x0) - (x1 - x0) * (z2 - z0)
                val nz = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0)

                val len = sqrt(nx * nx + ny * ny + nz * nz)

                if (len != 0f) {
                    val norm = NormI8.pack(nx / len, ny / len, nz / len)
                    data.putInt(index - STRIDE * 3 + NORMAL_OFFSET, norm)
                    data.putInt(index - STRIDE * 2 + NORMAL_OFFSET, norm)
                    data.putInt(index - STRIDE + NORMAL_OFFSET, norm)
                    data.putInt(index + NORMAL_OFFSET, norm)
                }
            }

            vertexCounter = (vertexCounter + 1) % 4
            index += STRIDE
            isWritingVertex = false
            vertexCount++

            ensureCapacity(index)
        }

        override fun addVertex(
            x: Float,
            y: Float,
            z: Float
        ): VertexConsumer {
            finishVertex()
            isWritingVertex = true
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
            buffer.putFloat(index + TEXTURE_OFFSET, u)
            buffer.putFloat(index + TEXTURE_OFFSET + 4, v)
            buffer.putInt(index + COLOR_OFFSET, color)
            buffer.putInt(index + NORMAL_OFFSET, NormI8.pack(nx, ny, nz))

            finishVertex0()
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
            val buffer = vertexBufferMap.data()
            buffer.putInt(index + COLOR_OFFSET, ColorARGB.toABGR(color))
            return this
        }

        override fun setUv(u: Float, v: Float): VertexConsumer {
            val buffer = vertexBufferMap.data()
            buffer.putFloat(index + TEXTURE_OFFSET, u)
            buffer.putFloat(index + TEXTURE_OFFSET + 4, v)
            return this
        }

        override fun setUv1(u: Int, v: Int) = this

        override fun setUv2(u: Int, v: Int) = this

        override fun setNormal(
            x: Float,
            y: Float,
            z: Float
        ): VertexConsumer {
            val buffer = vertexBufferMap.data()
            buffer.putInt(index + NORMAL_OFFSET, NormI8.pack(x, y, z))
            return this
        }

        override fun setLineWidth(width: Float) = this

        override fun setLight(packedLightCoords: Int) = this

        override fun setOverlay(packedOverlayCoords: Int) = this
    }

    data class RenderInfo(
        // keys are texture IDs
        @JvmField
        val batches: Map<Identifier, MultiDrawBatch>,
        @JvmField
        val isVisible: Boolean
    ) : AutoCloseable {
        override fun close() {
            batches.values.forEach { it.delete() }
        }
    }

    @JvmStatic
    fun render(isVisible: Boolean, renderer: (PoseStack, SubmitNodeCollector) -> Unit): RenderInfo {
        if (currentDraw != null) {
            throw IllegalStateException("Must end the current draw before starting a new one")
        }

        val draw = mutableMapOf<Identifier, MutableList<DrawRange>>().also { currentDraw = it }

        val poseStack = PoseStack()
        renderer(poseStack, storage)

        // clear things that shouldn't have shadows
        storage.submitsPerOrder.forEach { (order, collection) ->
            collection.flameSubmits.clear()
            collection.leashSubmits.clear()
            collection.particleGroupRenderers.clear()
            collection.shadowSubmits.clear()
            collection.nameTagSubmits.clear()
            collection.textSubmits.clear()
        }

        featureRenderDispatcher.renderAllFeatures()

        currentDraw = null

        draw.values.forEach { it.forEach { it.finishVertex() } }

        return RenderInfo(
            draw.mapValues { (texture, ranges) -> ranges.filter { it.vertexCount > 0 } }
                .filterValues { it.isNotEmpty() }
                .mapValues { (texture, ranges) ->
                    val batch = MultiDrawBatch(ranges.size)
                    var pElementCount = batch.pElementCount
                    var pBaseVertex = batch.pBaseVertex
                    var maxElementCount = 0

                    ranges.forEach { range ->
                        val elementCount = range.vertexCount / 4 * 6
                        maxElementCount = maxElementCount.coerceAtLeast(elementCount)
                        MemoryIntrinsics.putInt(pElementCount, elementCount)
                        MemoryIntrinsics.putInt(pBaseVertex, range.vertexOffset)

                        pElementCount += 4
                        pBaseVertex += 4
                    }

                    batch.size = ranges.size
                    batch.isFilled = true
                    batch.maxElementCount = maxElementCount.toLong()

                    batch
                },
            isVisible
        )
    }

    @JvmStatic
    fun getOrRender(entity: Entity): RenderInfo? {
        return entities.computeIfAbsent(entity) { entity ->
            val renderState = Minecraft.getInstance()
                .gameRenderer
                .gameRenderState
                .levelRenderState
                .entityRenderStates
                .firstOrNull { it.getData(Vibrancy.entityIdRenderStateKey) == entity.id }
                ?: return@computeIfAbsent null
            val camera = Minecraft.getInstance().gameRenderer.mainCamera

            render(Minecraft.getInstance().entityRenderDispatcher.shouldRender(
                entity,
                camera.cullFrustum,
                camera.position().x,
                camera.position().y,
                camera.position().z
            )) { pose, collector ->
                val camera = Minecraft.getInstance().gameRenderer.mainCamera.position()

                Minecraft.getInstance().entityRenderDispatcher.submit(
                    renderState,
                    Minecraft.getInstance().gameRenderer.gameRenderState.levelRenderState.cameraRenderState,
                    renderState.x - camera.x,
                    renderState.y - camera.y,
                    renderState.z - camera.z,
                    pose,
                    collector
                )
            }
        }
    }

    @JvmStatic
    fun getOrRender(blockEntityPos: BlockPos, viewport: Viewport): RenderInfo? {
        return blockEntities.computeIfAbsent(blockEntityPos.immutable()) { pos ->
            val renderState = Minecraft.getInstance()
                .gameRenderer
                .gameRenderState
                .levelRenderState
                .blockEntityRenderStates
                .firstOrNull { it.blockPos == pos }
                ?: return@computeIfAbsent null

            val section = SectionPos.of(blockEntityPos)
            val sectionManager = (SodiumWorldRenderer.instance() as SodiumWorldRendererAccessor).`vibrancy$renderSectionManager`()
            val sections = (sectionManager.regions.getForChunk(section.x, section.y, section.z) as RenderRegionAccessor).`vibrancy$sections`()

            render(
                sections[LocalSectionIndex.pack(section.x, section.y, section.z)].isVisible(viewport)
            ) { pose, collector ->
                val camera = Minecraft.getInstance().gameRenderer.mainCamera.position()

                pose.pushPose()
                pose.translate(
                    pos.x.toDouble() - camera.x,
                    pos.y.toDouble() - camera.y,
                    pos.z.toDouble() - camera.z
                )

                Minecraft.getInstance().blockEntityRenderDispatcher.submit(
                    renderState,
                    pose,
                    collector,
                    Minecraft.getInstance().gameRenderer.gameRenderState.levelRenderState.cameraRenderState
                )

                pose.popPose()
            }
        }
    }

    @JvmStatic
    fun List<RenderInfo>.condense(): Map<Identifier, List<MultiDrawBatch>> {
        val map = mutableMapOf<Identifier, MutableList<MultiDrawBatch>>()
        forEach { it.batches.forEach { (texture, batch) -> map.computeIfAbsent(texture) { mutableListOf() }.add(batch) } }
        return map
    }

    override fun getBuffer(renderType: RenderType): VertexConsumer {
        if (renderType.mode() != VertexFormat.Mode.QUADS) {
            return NoOpVertexConsumer
        }

        if (!renderType.format().contains(VertexFormatElement.POSITION) || !renderType.format().contains(VertexFormatElement.UV0)) {
            return NoOpVertexConsumer
        }

        @Suppress("CAST_NEVER_SUCCEEDS")
        val textures = ((renderType as RenderTypeAccessor).`vibrancy$state`() as RenderSetupAccessor).`vibrancy$textures`()
        val texture = (textures.values.singleOrNull() ?: textures["Sampler0"] ?: return NoOpVertexConsumer).location()

        val drawId = drawId + 1
        this.drawId = drawId

        return DrawRange(
            drawId = drawId,
            fillInColor = !renderType.format().contains(VertexFormatElement.COLOR),
            calculateNormals = !renderType.format().contains(VertexFormatElement.NORMAL)
        ).also { currentDraw!!.computeIfAbsent(texture) { mutableListOf() }.add(it) }
    }

    override fun endLastBatch() {
    }

    override fun endBatch() {
    }

    override fun endBatch(type: RenderType) {
    }

    @JvmStatic
    private fun resize(quadCapacity: Int): GpuBuffer {
        this.quadCapacity = quadCapacity

        vertexBuffer = RenderSystem.getDevice().createBuffer(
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
        vertexBufferMap = RenderSystem.getDevice().createCommandEncoder().mapBuffer(vertexBuffer, false, true)

        GlStateManager._glBindVertexArray(vertexArray)
        GlStateManager._glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, (indexBuffer as GlBufferAccessor).`sodium$getHandle`())
        GlStateManager._glBindBuffer(GL_ARRAY_BUFFER, (vertexBuffer as GlBufferAccessor).`sodium$getHandle`())

        DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL.elements.forEachIndexed { i, element ->
            if (!element.normalized && element.type != VertexFormatElement.Type.FLOAT) {
                glVertexAttribIPointer(i, element.count, GlConst.toGl(element.type), STRIDE, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL.getOffset(element).toLong())
            } else {
                glVertexAttribPointer(i, element.count, GlConst.toGl(element.type), element.normalized, STRIDE, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL.getOffset(element).toLong())
            }

            glEnableVertexAttribArray(i)
        }

        GlStateManager._glBindVertexArray(0)
        return vertexBuffer
    }

    @JvmStatic
    fun clear() {
        entities.forEach { (entity, info) -> info?.close() }
        entities.clear()
        blockEntities.forEach { (pos, info) -> info?.close() }
        blockEntities.clear()
        index = 0
    }
}