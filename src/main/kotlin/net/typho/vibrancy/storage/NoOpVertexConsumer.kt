package net.typho.vibrancy.storage

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.QuadInstance
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.resources.model.geometry.BakedQuad
import org.joml.Matrix3x2fc
import org.joml.Matrix4fc
import org.joml.Vector3fc

object NoOpVertexConsumer : VertexConsumer {
    override fun addVertex(
        x: Float,
        y: Float,
        z: Float
    ): VertexConsumer {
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
    }

    override fun addVertex(position: Vector3fc): VertexConsumer {
        return this
    }

    override fun addVertex(
        pose: PoseStack.Pose,
        position: Vector3fc
    ): VertexConsumer {
        return this
    }

    override fun addVertex(
        pose: PoseStack.Pose,
        x: Float,
        y: Float,
        z: Float
    ): VertexConsumer {
        return this
    }

    override fun addVertex(
        pose: Matrix4fc,
        x: Float,
        y: Float,
        z: Float
    ): VertexConsumer {
        return this
    }

    override fun setColor(
        r: Int,
        g: Int,
        b: Int,
        a: Int
    ): VertexConsumer {
        return this
    }

    override fun setColor(color: Int): VertexConsumer {
        return this
    }

    override fun setColor(
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ): VertexConsumer {
        return this
    }

    override fun setUv(u: Float, v: Float): VertexConsumer {
        return this
    }

    override fun setUv1(u: Int, v: Int): VertexConsumer {
        return this
    }

    override fun setUv2(u: Int, v: Int): VertexConsumer {
        return this
    }

    override fun setNormal(
        x: Float,
        y: Float,
        z: Float
    ): VertexConsumer {
        return this
    }

    override fun setNormal(
        pose: PoseStack.Pose,
        x: Float,
        y: Float,
        z: Float
    ): VertexConsumer {
        return this
    }

    override fun setNormal(
        pose: PoseStack.Pose,
        normal: Vector3fc
    ): VertexConsumer {
        return this
    }

    override fun setLineWidth(width: Float): VertexConsumer {
        return this
    }

    override fun setLight(packedLightCoords: Int): VertexConsumer {
        return this
    }

    override fun setOverlay(packedOverlayCoords: Int): VertexConsumer {
        return this
    }

    override fun putBlockBakedQuad(
        x: Float,
        y: Float,
        z: Float,
        quad: BakedQuad,
        instance: QuadInstance
    ) {
    }

    override fun putBakedQuad(
        pose: PoseStack.Pose,
        quad: BakedQuad,
        instance: QuadInstance
    ) {
    }

    override fun addVertexWith2DPose(
        pose: Matrix3x2fc,
        x: Float,
        y: Float
    ): VertexConsumer {
        return this
    }
}