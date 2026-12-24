package net.typho.vibrancy

import com.google.gson.JsonObject
import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.JsonOps
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.util.ARGB
import net.minecraft.util.ExtraCodecs
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.typho.vibrancy.storage.ConduitLight
import net.typho.vibrancy.storage.RaytracedLight
import net.typho.vibrancy.util.StateFunction
import org.joml.Vector3f
import org.joml.Vector3fc

interface BlockLightType {
    fun clear()

    fun load(id: Identifier, json: JsonObject)

    companion object {
        @JvmField
        val intColorCodec = Codec.either(
            ExtraCodecs.STRING_RGB_COLOR,
            ExtraCodecs.RGB_COLOR_CODEC
        ).xmap(
            { it.map({ it }, { it }) },
            { Either.left(it) }
        )

        @JvmField
        val colorCodec = intColorCodec.xmap(
            { ARGB.vector3fFromRGB24(it) },
            { ARGB.colorFromFloat(0f, it.x, it.y, it.z) }
        )
    }

    object Raytraced : BlockLightType {
        @JvmField
        val id = Vibrancy.id("raytraced")
        @JvmField
        val registry = mutableMapOf<BlockState, Pair<Info, (Level, BlockPos, BlockState) -> RaytracedLight>>()

        override fun clear() {
            registry.clear()
        }

        override fun load(id: Identifier, json: JsonObject) {
            val key = ResourceKey.create(Registries.BLOCK, id)
            BuiltInRegistries.BLOCK.get(key).ifPresent { block ->
                val colorCodec = StateFunction.codec(colorCodec, block.value().stateDefinition)
                val floatCodec = StateFunction.codec(Codec.FLOAT, block.value().stateDefinition)
                val radiusCodec = StateFunction.codec(Codec.floatRange(0f, RaytracedLight.MAX_LIGHT_RADIUS.toFloat()), block.value().stateDefinition)
                val booleanCodec = StateFunction.codec(Codec.BOOL, block.value().stateDefinition)
                val offsetCodec = StateFunction.codec(ExtraCodecs.VECTOR3F.validate {
                    if (it.x() !in 0f..1f || it.y() !in 0f..1f || it.z() !in 0f..1f) {
                        DataResult.error { "Offset must be in range [0, 1], got $it" }
                    } else {
                        DataResult.success(it)
                    }
                }, block.value().stateDefinition)

                val color = colorCodec.decode(JsonOps.INSTANCE, json.remove("color") ?: throw NullPointerException("Block light $id does not specify a color")).getOrThrow(::IllegalStateException).first
                val brightness = json.remove("brightness")?.let { floatCodec.decode(JsonOps.INSTANCE, it).getOrThrow(::IllegalStateException).first } ?: StateFunction(1f)
                val radius = json.remove("radius")?.let { radiusCodec.decode(JsonOps.INSTANCE, it).getOrThrow(::IllegalStateException).first } ?: StateFunction(16f)
                val enabled = json.remove("enabled")?.let { booleanCodec.decode(JsonOps.INSTANCE, it).getOrThrow(::IllegalStateException).first } ?: StateFunction(true)
                val offset = json.remove("offset")?.let { offsetCodec.decode(JsonOps.INSTANCE, it).getOrThrow(::IllegalStateException).first } ?: StateFunction(Vector3f(0.5f))

                for (state in block.value().stateDefinition.possibleStates) {
                    if (enabled(state)) {
                        val info = Info(
                            color(state).mul(brightness(state), Vector3f()),
                            radius(state),
                            offset(state)
                        )
                        registry[state] = info to { level, pos, state -> RaytracedLight(level, pos, state, info) }
                    }
                }

                if (!json.isEmpty) {
                    throw IllegalStateException("Extra fields in block light $id: ${json.keySet()}")
                }
            }
        }

        data class Info(
            @JvmField
            val color: Vector3fc,
            @JvmField
            val radius: Float,
            @JvmField
            val offset: Vector3fc
        )
    }

    // TODO better system for this
    object Conduit : BlockLightType {
        @JvmField
        val id = Vibrancy.id("conduit")

        override fun clear() {
        }

        override fun load(id: Identifier, json: JsonObject) {
            val key = ResourceKey.create(Registries.BLOCK, id)
            BuiltInRegistries.BLOCK.get(key).ifPresent { block ->
                val colorCodec = StateFunction.codec(colorCodec, block.value().stateDefinition)
                val floatCodec = StateFunction.codec(Codec.FLOAT, block.value().stateDefinition)
                val radiusCodec = StateFunction.codec(Codec.floatRange(0f, RaytracedLight.MAX_LIGHT_RADIUS.toFloat()), block.value().stateDefinition)
                val booleanCodec = StateFunction.codec(Codec.BOOL, block.value().stateDefinition)

                val color = colorCodec.decode(JsonOps.INSTANCE, json.remove("color") ?: throw NullPointerException("Block light $id does not specify a color")).getOrThrow(::IllegalStateException).first
                val brightness = json.remove("brightness")?.let { floatCodec.decode(JsonOps.INSTANCE, it).getOrThrow(::IllegalStateException).first } ?: StateFunction(1f)
                val radius = json.remove("radius")?.let { radiusCodec.decode(JsonOps.INSTANCE, it).getOrThrow(::IllegalStateException).first } ?: StateFunction(16f)
                val enabled = json.remove("enabled")?.let { booleanCodec.decode(JsonOps.INSTANCE, it).getOrThrow(::IllegalStateException).first } ?: StateFunction(true)

                for (state in block.value().stateDefinition.possibleStates) {
                    if (enabled(state)) {
                        val info = Raytraced.Info(
                            color(state).mul(brightness(state), Vector3f()),
                            radius(state),
                            Vector3f(0.5f)
                        )
                        Raytraced.registry[state] = info to { level, pos, state -> ConduitLight(level, pos, state, info) }
                    }
                }

                if (!json.isEmpty) {
                    throw IllegalStateException("Extra fields in block light $id: ${json.keySet()}")
                }
            }
        }
    }

    object Subtle : BlockLightType {
        @JvmField
        val id = Vibrancy.id("subtle")
        @JvmField
        val registry = mutableMapOf<BlockState, Info>()

        override fun clear() {
            registry.clear()
        }

        override fun load(id: Identifier, json: JsonObject) {
            val key = ResourceKey.create(Registries.BLOCK, id)
            BuiltInRegistries.BLOCK.get(key).ifPresent { block ->
                val colorCodec = StateFunction.codec(intColorCodec, block.value().stateDefinition)
                val brightnessCodec = StateFunction.codec(Codec.floatRange(0f, 1f), block.value().stateDefinition)
                val booleanCodec = StateFunction.codec(Codec.BOOL, block.value().stateDefinition)

                val color = colorCodec.decode(JsonOps.INSTANCE, json.remove("color") ?: throw NullPointerException("Block light $id does not specify a color")).getOrThrow(::IllegalStateException).first
                val brightness = json.remove("brightness")?.let { brightnessCodec.decode(JsonOps.INSTANCE, it).getOrThrow(::IllegalStateException).first } ?: StateFunction(1f)
                val enabled = json.remove("enabled")?.let { booleanCodec.decode(JsonOps.INSTANCE, it).getOrThrow(::IllegalStateException).first } ?: StateFunction(true)

                for (state in block.value().stateDefinition.possibleStates) {
                    if (enabled(state)) {
                        registry[state] = Info(ARGB.multiply(color(state), ARGB.gray(brightness(state))))
                    }
                }

                if (!json.isEmpty) {
                    throw IllegalStateException("Extra fields in block light $id: ${json.keySet()}")
                }
            }
        }

        data class Info(
            @JvmField
            val color: Int
        )
    }
}