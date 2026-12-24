package net.typho.vibrancy.storage

import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.systems.RenderSystem
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.entity.ConduitBlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.typho.vibrancy.BlockLightType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

open class ConduitLight(
    level: Level,
    pos: BlockPos,
    state: BlockState,
    info: BlockLightType.Raytraced.Info
) : RaytracedLight(level, pos, state, info) {
    @JvmField
    val infoBufferOffsetField = infoBuffer.slice(16, 12)
    @JvmField
    val blockEntity = level.getBlockEntity(pos) as? ConduitBlockEntity

    override fun infoBufferUsage() = super.infoBufferUsage() or GpuBuffer.USAGE_COPY_DST

    override fun isEnabled() = blockEntity?.isActive ?: false

    override fun isShadowMapPersistentlyDirty() = true

    override fun updateShadowMap(context: DrawContext) {
        val blockEntity = blockEntity!!
        val partialTicks = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(false)
        val y = sin((blockEntity.tickCount + partialTicks) * 0.1f) / 2f + 0.5f

        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(
            infoBufferOffsetField,
            ByteBuffer.allocateDirect(12)
                .order(ByteOrder.nativeOrder())
                .putFloat(0.5f)
                .putFloat(0.3f + (y + y * y) * 0.2f)
                .putFloat(0.5f)
                .flip()
        )

        super.updateShadowMap(context)
    }
}