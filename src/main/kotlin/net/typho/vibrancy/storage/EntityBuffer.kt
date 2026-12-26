package net.typho.vibrancy.storage

import com.mojang.blaze3d.PrimitiveTopology
import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.buffers.GpuBufferSlice
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.*
import net.caffeinemc.mods.sodium.api.util.ColorABGR
import net.caffeinemc.mods.sodium.api.util.ColorARGB
import net.caffeinemc.mods.sodium.api.util.NormI8
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter
import net.caffeinemc.mods.sodium.api.vertex.serializer.VertexSerializerRegistry
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.RenderBuffers
import net.minecraft.client.renderer.StagedVertexBuffer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.SubmitNodeStorage
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.Entity
import net.typho.vibrancy.UnsafeUtil
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.Vibrancy.isVisible
import net.typho.vibrancy.ext.EntityRenderStateExt
import net.typho.vibrancy.mixin.collection.RenderRegionAccessor
import net.typho.vibrancy.mixin.collection.RenderSetupAccessor
import net.typho.vibrancy.mixin.collection.RenderTypeAccessor
import net.typho.vibrancy.mixin.collection.SodiumWorldRendererAccessor
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import java.util.function.Supplier
import kotlin.math.sqrt

object EntityBuffer : AutoCloseable {
    const val POSITION_OFFSET = 0
    const val POSITION_SIZE = 3 * Float.SIZE_BYTES

    const val TEXTURE_OFFSET = POSITION_OFFSET + POSITION_SIZE
    const val TEXTURE_SIZE = 2 * Float.SIZE_BYTES

    const val COLOR_OFFSET = TEXTURE_OFFSET + TEXTURE_SIZE
    const val COLOR_SIZE = Int.SIZE_BYTES

    const val NORMAL_OFFSET = COLOR_OFFSET + COLOR_SIZE
    const val NORMAL_SIZE = Int.SIZE_BYTES

    const val STRIDE = NORMAL_OFFSET + NORMAL_SIZE

    // capacity (in quads) of the vertex and index buffers
    private var quadCapacity = 0
    // index (in bytes) that the current vertex is being written to the vertex buffer
    private var index = 0
    private var currentDrawRange: DrawRange? = null

    private val storage = SubmitNodeStorage()
    private val stagedVertexBuffer = UnsafeUtil.create<Staged>(
        // don't allocate anything in Staged
    )
    private val featureRenderDispatcher = FeatureRenderDispatcher(
        UnsafeUtil.create<RenderBuffers>(
            // the other fields in RenderBuffers are just for section rendering so we don't need them
            "stagedVertexBuffer" to stagedVertexBuffer
        ),
        Minecraft.getInstance().modelManager,
        Minecraft.getInstance().atlasManager,
        Minecraft.getInstance().font,
        Minecraft.getInstance().gameRenderer.gameRenderState()
    )
    private var currentDraw: MutableMap<TextureKey, MutableList<DrawRange>>? = null

    private val entities = mutableMapOf<Entity, Instance?>()
    private val blockEntities = mutableMapOf<BlockPos, Instance?>()

    private var vertexBufferMap: GpuBufferSlice.MappedView? = null
        set(value) {
            field?.close()
            field = value
        }
    private var vertexBuffer: GpuBuffer = resize(512)
    private var frameCounter = 0

    @JvmField
    val ignoredTextures = mutableSetOf(
        Identifier.withDefaultNamespace("textures/entity/beacon/beacon_beam.png"),
        Identifier.withDefaultNamespace("textures/misc/enchanted_glint_item.png"),
        Identifier.withDefaultNamespace("textures/misc/enchanted_glint_armor.png"),
    )

    fun get(): GpuBuffer {
        vertexBufferMap = null
        return vertexBuffer
    }

    override fun close() {
        vertexBufferMap = null
        vertexBuffer.close()
    }

    class Staged private constructor(
        label: Supplier<String>,
        initialCapacity: Int
    ) : StagedVertexBuffer(label, initialCapacity) {
        override fun appendDraw(
            format: VertexFormat,
            primitiveTopology: PrimitiveTopology
        ): Draw {
            return Draw(format, primitiveTopology, null)
        }

        override fun appendDraw(
            format: VertexFormat,
            primitiveTopology: PrimitiveTopology,
            quadSorting: VertexSorting?
        ) = appendDraw(format, primitiveTopology)

        fun appendDraw(
            format: VertexFormat,
            primitiveTopology: PrimitiveTopology,
            texture: Identifier,
            translucent: Boolean
        ) = TexturedDraw(format, primitiveTopology, TextureKey(texture, translucent))

        fun appendDraw(renderType: RenderType): Draw {
            val texture = getTexture(renderType) ?: return appendDraw(renderType.format(), renderType.primitiveTopology())

            return appendDraw(renderType.format(), renderType.primitiveTopology(), texture.location, renderType.hasBlending())
        }

        override fun getVertexBuilder(draw: Draw): VertexConsumer {
            if (draw !is TexturedDraw) {
                return NoOpVertexConsumer
            }

            return getBuffer(draw.format, draw.primitiveTopology, draw.texture)
        }

        override fun upload() {
        }

        override fun getExecuteInfo(draw: Draw): ExecuteInfo? {
            throw UnsupportedOperationException()
        }

        override fun endDraw() {
        }

        override fun endFrame() {
        }

        override fun close() {
        }
    }

    class TexturedDraw(
        format: VertexFormat,
        primitiveTopology: PrimitiveTopology,
        @JvmField
        val texture: TextureKey
    ) : StagedVertexBuffer.Draw(format, primitiveTopology, null)

    private fun ensureCapacity(bytes: Int) {
        if (bytes >= vertexBuffer.size()) {
            val quads = bytes / STRIDE / 4
            val newSize = (quadCapacity * 2).coerceAtLeast(quads)
            println("Resizing vibrancy entity buffer to $newSize quads")
            vertexBufferMap = null
            val old = vertexBuffer
            resize(newSize)

            if (index > 0) {
                RenderSystem.getDevice().createCommandEncoder().copyToBuffer(old.slice(0L, index.toLong()), vertexBuffer.slice(0L, index.toLong()))
            }

            old.close()
        }
    }

    private fun resize(quadCapacity: Int): GpuBuffer {
        this.quadCapacity = quadCapacity

        vertexBuffer = RenderSystem.getDevice().createBuffer(
            { "Vibrancy entity buffer" },
            GpuBuffer.USAGE_MAP_WRITE or GpuBuffer.USAGE_COPY_DST or GpuBuffer.USAGE_COPY_SRC or GpuBuffer.USAGE_VERTEX,
            quadCapacity.toLong() * 4 * STRIDE
        )

        return vertexBuffer
    }

    data class DrawRange(
        @JvmField
        val texture: TextureKey,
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
        private var isWritingVertex = false
        // vertex count inside the current quad (0-3)
        private var vertexCounter = 0
        private val buffer = vertexBufferMap ?: vertexBuffer.map(false, true).also { vertexBufferMap = it }
        @JvmField
        val frameId = frameCounter

        fun put(batch: MultiDrawBatch, index: Int) {
            if (frameId != frameCounter) {
                throw IllegalStateException("Entity draw range $texture was used after its frame ended")
            }

            batch.put(index, vertexCount / 4 * 6, vertexOffset, 0)
        }

        fun checkValid() {
            if (currentDrawRange !== this) {
                throw IllegalStateException("Ended entity draw range $texture was used (${currentDrawRange?.texture} is current)")
            }
        }

        fun finishVertex() {
            if (isWritingVertex) {
                finishVertex0()
            }
        }

        override fun `sodium$push`(
            stack: MemoryStack,
            ptr: Long,
            count: Int,
            format: VertexFormat
        ) {
            val endIndex = index + count * STRIDE
            ensureCapacity(endIndex)
            VertexSerializerRegistry.instance()
                .get(format, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL)
                .serialize(ptr, MemoryUtil.memAddress(buffer.data(), index), count)

            vertexCounter = (vertexCounter + count) % 4
            index = endIndex
            isWritingVertex = false
            vertexCount += count
        }

        private fun finishVertex0() {
            checkValid()

            if (fillInColor) {
                buffer.data().putInt(index - STRIDE + COLOR_OFFSET, 0xFFFFFFFF.toInt())
            }

            if (calculateNormals && vertexCounter == 3) {
                val data = buffer.data()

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
            val buffer = buffer.data()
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

            val buffer = buffer.data()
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
            val buffer = buffer.data()
            buffer.putInt(index + COLOR_OFFSET, ColorARGB.toABGR(color))
            return this
        }

        override fun setUv(u: Float, v: Float): VertexConsumer {
            val buffer = buffer.data()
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
            val buffer = buffer.data()
            buffer.putInt(index + NORMAL_OFFSET, NormI8.pack(x, y, z))
            return this
        }

        override fun setLineWidth(width: Float) = this

        override fun setLight(packedLightCoords: Int) = this

        override fun setOverlay(packedOverlayCoords: Int) = this
    }

    data class TextureKey(
        @JvmField
        val location: Identifier,
        @JvmField
        val translucent: Boolean
    ) {
        override fun toString(): String {
            return if (translucent) "$location (translucent)" else location.toString()
        }
    }

    data class BakedTextureKey(
        @JvmField
        val location: Identifier,
        @JvmField
        val texture: AbstractTexture,
        @JvmField
        val translucent: Boolean
    ) {
        override fun toString(): String {
            return if (translucent) "$location (translucent)" else location.toString()
        }
    }

    data class Instance(
        // keys are texture IDs
        @JvmField
        val ranges: Map<TextureKey, List<DrawRange>>,
        @JvmField
        val isVisible: Boolean
    )

    data class Baked(
        // keys are texture IDs
        @JvmField
        val batches: Map<BakedTextureKey, MultiDrawBatch>
    ) : AutoCloseable {
        override fun close() {
            batches.values.forEach { it.delete() }
        }
    }

    @JvmStatic
    fun render(isVisible: Boolean, renderer: (PoseStack, SubmitNodeCollector) -> Unit): Instance? {
        if (currentDraw != null) {
            throw IllegalStateException("Must end the current draw before starting a new one")
        }

        val draw = mutableMapOf<TextureKey, MutableList<DrawRange>>().also { currentDraw = it }

        val poseStack = PoseStack()
        renderer(poseStack, storage)

        // clear things that shouldn't have shadows
        storage.submitsPerOrder.forEach { [order, collection] ->
            collection.shadows.clear()
            collection.nameTags.clear()
            collection.seeThroughNameTags.sortInto { node, strictlyOrdered -> }
            collection.texts.clear()
            collection.gizmos.clear()
            collection.breakingOverlay.clear()
            collection.outline.clear()
        }

        featureRenderDispatcher.renderAllFeatures(storage)

        currentDrawRange?.finishVertex()
        currentDrawRange = null
        currentDraw = null

        val batches = draw.mapValues { [texture, ranges] -> ranges.filter { it.vertexCount > 0 } }
            .filterValues { it.isNotEmpty() }

        if (batches.isEmpty()) {
            return null
        }

        return Instance(batches, isVisible)
    }

    // still has frustum culling even though it doesnt take a Viewport
    @JvmStatic
    fun getOrRender(entity: Entity): Instance? {
        return entities.computeIfAbsent(entity) { entity ->
            val camera = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState

            var renderState = Minecraft.getInstance()
                .gameRenderer
                .gameRenderState()
                .levelRenderState
                .entityRenderStates
                .firstOrNull { (it as EntityRenderStateExt).`vibrancy$entityId`() == entity.id }
            var visible = Minecraft.getInstance().entityRenderDispatcher.shouldRender(
                entity,
                camera.cullFrustum,
                camera.pos.x,
                camera.pos.y,
                camera.pos.z
            )

            if (renderState == null) {
                if (entity == Minecraft.getInstance().player) {
                    val tickDelta = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(false)
                    renderState = Minecraft.getInstance().entityRenderDispatcher.extractEntity(entity, tickDelta)
                    visible = false
                } else {
                    return@computeIfAbsent null
                }
            }

            render(visible) { pose, collector ->
                val fire = renderState.displayFireAnimation
                val shadow = renderState.shadowPieces.toList()
                renderState.displayFireAnimation = false
                renderState.shadowPieces.clear()

                Minecraft.getInstance().entityRenderDispatcher.submit(
                    renderState,
                    camera,
                    renderState.x - camera.pos.x,
                    renderState.y - camera.pos.y,
                    renderState.z - camera.pos.z,
                    pose,
                    collector
                )

                renderState.displayFireAnimation = fire
                renderState.shadowPieces.addAll(shadow)
            }
        }
    }

    @JvmStatic
    fun getOrRender(blockEntityPos: BlockPos, viewport: Viewport): Instance? {
        return blockEntities.computeIfAbsent(blockEntityPos.immutable()) { pos ->
            val renderState = Minecraft.getInstance()
                .gameRenderer
                .gameRenderState()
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
                val camera = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState

                pose.pushPose()
                pose.translate(
                    pos.x.toDouble() - camera.pos.x,
                    pos.y.toDouble() - camera.pos.y,
                    pos.z.toDouble() - camera.pos.z
                )

                Minecraft.getInstance().blockEntityRenderDispatcher.submit(
                    renderState,
                    pose,
                    collector,
                    camera
                )

                pose.popPose()
            }
        }
    }

    @JvmStatic
    val List<Instance>.maxElementCount: Int
        get() {
            val batches = mutableMapOf<TextureKey, MutableList<DrawRange>>()
            forEach { it.ranges.forEach { [texture, ranges] -> batches.computeIfAbsent(texture) { mutableListOf() }.addAll(ranges) } }
            return batches.values.maxOfOrNull { it.maxOfOrNull { it.vertexCount / 4 * 6 } ?: 0 } ?: 0
        }

    @JvmStatic
    fun List<Instance>.bake(): Baked {
        val batches = mutableMapOf<TextureKey, MutableList<DrawRange>>()
        forEach { it.ranges.forEach { [texture, ranges] -> batches.computeIfAbsent(texture) { mutableListOf() }.addAll(ranges) } }
        return Baked(
            batches.mapValues { [texture, ranges] ->
                val batch = MultiDrawBatch.newBatch(ranges.sumOf { it.vertexCount })

                ranges.forEachIndexed { index, range ->
                    range.put(batch, index)
                }

                batch.size = ranges.size
                batch.isFilled = true
                batch
            }.mapKeys { [texture, ranges] ->
                BakedTextureKey(texture.location, Minecraft.getInstance().textureManager.getTexture(texture.location), texture.translucent)
            }
        )
    }

    fun getTexture(renderType: RenderType): RenderSetup.TextureBinding? {
        @Suppress("CAST_NEVER_SUCCEEDS")
        val textures = ((renderType as RenderTypeAccessor).`vibrancy$state`() as RenderSetupAccessor).`vibrancy$textures`()
        return textures.values.singleOrNull() ?: textures["Sampler0"]
    }

    fun getBuffer(format: VertexFormat, topology: PrimitiveTopology, texture: TextureKey): VertexConsumer {
        if (topology != PrimitiveTopology.QUADS) {
            return NoOpVertexConsumer
        }

        if (!format.contains("UV0")) {
            return NoOpVertexConsumer
        }

        if (ignoredTextures.contains(texture.location)) {
            return NoOpVertexConsumer
        }

        currentDrawRange?.finishVertex()

        return DrawRange(
            texture = texture,
            fillInColor = !format.contains("Color"),
            calculateNormals = !format.contains("Normal")
        ).also {
            this.currentDrawRange = it
            currentDraw!!.computeIfAbsent(texture) { mutableListOf() }.add(it)
        }
    }

    @JvmStatic
    fun clear() {
        entities.clear()
        blockEntities.clear()
        index = 0
        frameCounter++
    }
}