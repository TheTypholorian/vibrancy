package net.typho.vibrancy.storage

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.GpuSampler
import com.mojang.blaze3d.textures.GpuTexture
import com.mojang.blaze3d.vulkan.*
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection
import net.typho.vibrancy.UnsafeUtil
import net.typho.vibrancy.mixin.extension.VulkanCommandEncoderAccessor
import net.typho.vibrancy.mixin.render.GpuDeviceAccessor
import org.lwjgl.system.MemoryStack
import org.lwjgl.util.vma.Vma
import org.lwjgl.util.vma.Vma.VMA_MEMORY_USAGE_GPU_ONLY
import org.lwjgl.util.vma.Vma.vmaDestroyImage
import org.lwjgl.util.vma.VmaAllocationCreateInfo
import org.lwjgl.vulkan.VK10.*
import org.lwjgl.vulkan.VK13.VK_ACCESS_NONE
import org.lwjgl.vulkan.VkBufferImageCopy
import org.lwjgl.vulkan.VkImageCreateInfo
import org.lwjgl.vulkan.VkImageMemoryBarrier
import org.lwjgl.vulkan.VkImageViewCreateInfo
import java.nio.ByteBuffer

class VkSubtleLightSection(
    section: RenderSection?
) : SubtleLightSection(section) {
    @JvmField
    val device = (RenderSystem.getDevice() as GpuDeviceAccessor).`vibrancy$backend`() as VulkanDevice
    @JvmField
    val vkImage: Long
    @JvmField
    val vkImageView: Long
    @JvmField
    val vmaAllocation: Long
    @JvmField
    val view: VulkanGpuTextureView

    init {
        val format = GpuFormat.RGBA8_UNORM
        val usage = GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING

        MemoryStack.stackPush().use { stack ->
            val imageCreateInfo = VkImageCreateInfo.calloc(stack).`sType$Default`()
            imageCreateInfo.imageType(VK_IMAGE_TYPE_3D)
            imageCreateInfo.extent().set(SIZE, SIZE, SIZE)
            imageCreateInfo.mipLevels(1)
            imageCreateInfo.arrayLayers(1)
            imageCreateInfo.format(VulkanConst.toVk(format))
            imageCreateInfo.tiling(VK_IMAGE_TILING_OPTIMAL)
            imageCreateInfo.initialLayout(VK_IMAGE_LAYOUT_UNDEFINED)
            imageCreateInfo.usage(VulkanConst.textureUsageToVk(usage, format))
            imageCreateInfo.sharingMode(VK_SHARING_MODE_EXCLUSIVE)
            imageCreateInfo.samples(VK_SAMPLE_COUNT_1_BIT)
            imageCreateInfo.flags(0)
            val allocationCreateInfo = VmaAllocationCreateInfo.calloc(stack)
            allocationCreateInfo.usage(VMA_MEMORY_USAGE_GPU_ONLY)
            val imageHandlePtr = stack.callocLong(1)
            val allocationHandlePtr = stack.callocPointer(1)
            VulkanUtils.crashIfFailure(
                device,
                Vma.vmaCreateImage(
                    device.vma(),
                    imageCreateInfo,
                    allocationCreateInfo,
                    imageHandlePtr,
                    allocationHandlePtr,
                    null
                ),
                "Failed to create image"
            )
            vkImage = imageHandlePtr.get(0)
            vmaAllocation = allocationHandlePtr.get(0)
            val barrier = VkImageMemoryBarrier.calloc(1, stack).`sType$Default`()
            barrier.oldLayout(VK_IMAGE_LAYOUT_UNDEFINED)
            barrier.newLayout(VK_IMAGE_LAYOUT_GENERAL)
            barrier.srcAccessMask(VK_ACCESS_NONE)
            barrier.dstAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT)
            barrier.srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
            barrier.dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
            barrier.image(vkImage)
            var subresourceRange = barrier.subresourceRange()
            subresourceRange.aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
            subresourceRange.baseMipLevel(0)
            subresourceRange.levelCount(1)
            subresourceRange.baseArrayLayer(0)
            subresourceRange.layerCount(1)
            vkCmdPipelineBarrier(
                (device.createCommandEncoder() as VulkanCommandEncoderAccessor).`vibrancy$textureInitCommandBuffer`(),
                VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                VK_PIPELINE_STAGE_TRANSFER_BIT,
                0,
                null,
                null,
                barrier
            )

            val imageViewCreateInfo = VkImageViewCreateInfo.calloc(stack).`sType$Default`()
            imageViewCreateInfo.image(vkImage)
            imageViewCreateInfo.viewType(VK_IMAGE_VIEW_TYPE_3D)
            imageViewCreateInfo.format(VulkanConst.toVk(format))
            subresourceRange = imageViewCreateInfo.subresourceRange()
            subresourceRange.aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
            subresourceRange.baseMipLevel(0)
            subresourceRange.levelCount(1)
            subresourceRange.baseArrayLayer(0)
            subresourceRange.layerCount(1)
            val handlePtr = stack.callocLong(1)
            VulkanUtils.crashIfFailure(
                device,
                vkCreateImageView(device.vkDevice(), imageViewCreateInfo, null, handlePtr),
                "Failed to create VkImageView"
            )
            vkImageView = handlePtr.get(0)
        }

        view = UnsafeUtil.create(
            "device" to device,
            "vkImageView" to vkImageView,
            "closed" to false
        )
    }

    override fun upload(data: ByteBuffer) {
        val encoder = device.createCommandEncoder()
        encoder as VulkanCommandEncoderAccessor
        val stagingBuffer = encoder.transientMemory().uploadStaging(data, 1, 16)

        MemoryStack.stackPush().use { stack ->
            val region = VkBufferImageCopy.calloc(1, stack)
            region.bufferOffset(stagingBuffer.offset())
            region.bufferRowLength(0)
            region.bufferImageHeight(0)
            val imageSubresource = region.imageSubresource()
            imageSubresource.aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
            imageSubresource.mipLevel(0)
            imageSubresource.baseArrayLayer(0)
            imageSubresource.layerCount(1)
            region.imageOffset().set(0, 0, 0)
            region.imageExtent().set(SIZE, SIZE, SIZE)
            vkCmdCopyBufferToImage(
                encoder.`vibrancy$commandBuffer`(),
                (stagingBuffer.buffer() as VulkanGpuBuffer).vkBuffer(),
                vkImage,
                1,
                region
            )
            encoder.`vibrancy$memoryBarrier`(stack)
        }
    }

    override fun bind(pass: RenderPass, name: String, sampler: GpuSampler) {
        pass.bindTexture(name, view, sampler)
    }

    override fun close() {
        super.close()
        device.createCommandEncoder().queueForDestroy {
            vkDestroyImageView(device.vkDevice(), vkImageView, null)
            vmaDestroyImage(device.vma(), vkImage, vmaAllocation)
        }
    }
}