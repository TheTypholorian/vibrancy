package net.typho.vibrancy.debug

import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer
import net.minecraft.client.gui.components.debug.DebugScreenEntry
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner
import net.minecraft.network.chat.Component
import net.minecraft.world.level.Level
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.typho.vibrancy.SkyLight
import net.typho.vibrancy.Vibrancy
import net.typho.vibrancy.storage.RaytracedLight
import net.typho.vibrancy.util.ShadowMap
import org.joml.Vector3f
import java.text.NumberFormat

object VibrancyDebugInfo : DebugScreenEntry {
    @JvmField
    val numberFormat = NumberFormat.getInstance()
    @JvmField
    var selectedLight: RaytracedLight? = null

    init {
        numberFormat.setMaximumFractionDigits(2)
    }

    override fun display(
        displayer: DebugScreenDisplayer,
        serverOrClientLevel: Level?,
        clientChunk: LevelChunk?,
        serverChunk: LevelChunk?
    ) {
        val allBlockLightStorages = Vibrancy.allBlockLightStorages()

        val group = Vibrancy.id("group")
        val numBlockLights = allBlockLightStorages.sumOf { it.raytracedLights.size }
        val numSubtleLights = allBlockLightStorages.sumOf { it.subtleLights.size }
        val numberFormat = NumberFormat.getInstance()

        fun checkCount(type: String, `actual`: Int, expected: Int) {
            if (actual == expected) {
                displayer.addToGroup(group, "- $type: $actual")
            } else {
                displayer.addToGroup(group, "- ${ChatFormatting.RED}${ChatFormatting.BOLD}$type: $actual (Expected $expected! This is a problem, please report it)")
            }
        }

        displayer.addToGroup(group, "${ChatFormatting.BOLD}Vibrancy")
        displayer.addToGroup(group, "- Sections changed: ${Vibrancy.sectionsChangedThisFrame}")
        displayer.addToGroup(group, "- Draw calls: ${Vibrancy.drawCallsThisFrame}")

        displayer.addToGroup(group, "${ChatFormatting.UNDERLINE}Raytraced Lights")
        val avgCollects = allBlockLightStorages.flatMap { it.raytracedLights.values.map { it.numCollects } }.average()
        val avgUpdates = allBlockLightStorages.flatMap { it.raytracedLights.values.map { it.numUpdates } }.average()
        displayer.addToGroup(group, "- Collected (this frame): ${allBlockLightStorages.sumOf { it.lightsCollected }} (avg. ${numberFormat.format(avgCollects)})")
        displayer.addToGroup(group, "- Updated (this frame): ${allBlockLightStorages.sumOf { it.lightsUpdated }} (avg. ${numberFormat.format(avgUpdates)})")
        displayer.addToGroup(group, "- Rendered: ${allBlockLightStorages.sumOf { it.lightsRendered }}/$numBlockLights")

        displayer.addToGroup(group, "${ChatFormatting.UNDERLINE}Subtle Lights")
        val avgSubtleCollects = allBlockLightStorages.flatMap { it.subtleLights.values.map { it.numCollects } }.average()
        val avgSubtleUpdates = allBlockLightStorages.flatMap { it.subtleLights.values.map { it.numUpdates } }.average()
        displayer.addToGroup(group, "- Collected (this frame): ${allBlockLightStorages.sumOf { it.subtleLightsCollected }} (avg. ${numberFormat.format(avgSubtleCollects)})")
        displayer.addToGroup(group, "- Updated (this frame): ${allBlockLightStorages.sumOf { it.subtleLightsUpdated }} (avg. ${numberFormat.format(avgSubtleUpdates)})")
        displayer.addToGroup(group, "- Rendered: ${allBlockLightStorages.sumOf { it.subtleLightsRendered }}/$numSubtleLights")

        displayer.addToGroup(group, "${ChatFormatting.UNDERLINE}Sky Light")

        if (SkyLight.isRendered) {
            // TODO
        } else {
            displayer.addToGroup(group, "- Not rendered")
        }

        displayer.addToGroup(group, "${ChatFormatting.UNDERLINE}Memory Usage")

        checkCount("Block lights", RaytracedLight.count, numBlockLights)
        checkCount("Block light batches", RaytracedLight.BatchGroup.count, allBlockLightStorages.sumOf { it.raytracedLights.values.sumOf { it.batches.size } })
        checkCount("Shadow maps", ShadowMap.count, allBlockLightStorages.sumOf { it.raytracedLights.values.sumOf { it.numShadowMaps } } + SkyLight.NUM_SHADOW_MAPS)
        checkCount("Translucent shadow map textures", ShadowMap.translucentCount, allBlockLightStorages.sumOf { it.raytracedLights.values.sumOf { it.numTranslucentShadowMaps } } + (if (SkyLight.shadowMap.translucent == null) 0 else 1))
    }

    @JvmStatic
    fun displayExtra(graphics: GuiGraphicsExtractor) {
        fun line(text: Component) = ClientTooltipComponent.create(text.visualOrderText)

        fun line(text: String) = line(Component.literal(text))

        val hitResult = Minecraft.getInstance().hitResult

        if (hitResult?.type == HitResult.Type.BLOCK) {
            hitResult as BlockHitResult
            val light = Vibrancy.getBlockLightAt(hitResult.blockPos)

            if (light != null) {
                selectedLight = light
                graphics.tooltip(
                    Minecraft.getInstance().font,
                    buildList {
                        add(line("Raytraced Light at x=${light.pos.x}, y=${light.pos.y}, z=${light.pos.z}"))
                        add(line(Component.literal("- Block: ").append(light.state.block.name)))
                        add(line("- Crosses ${light.sections.size} region(s), ${light.sections.values.sumOf { it.size }} section(s)"))
                        add(line("- Collected ${light.numCollects} times${if (light.collectDirty) " (dirty)" else ""}"))
                        add(line("- Updated ${light.numUpdates} times${if (light.updateDirty) " (dirty)" else ""}"))

                        if (light.animatedTextures.isNotEmpty()) {
                            add(line("- ${light.animatedTextures.size} animated texture(s)"))
                        }

                        add(line("Shadow Map:"))
                        add(ShadowMapTooltipComponent(light.shadowMap.solid.colorTextureView!!, 144))
                        add(ShadowMapTooltipComponent(light.shadowMap.solid.depthTextureView!!, 144))

                        add(line(if (light.shadowMap.translucent == null) "No translucent" else "Has translucent"))

                        add(line(Component.literal("Press ").append(Vibrancy.debugReloadSelectedLight.translatedKeyMessage).append(" to force reload this light")))
                    },
                    graphics.guiWidth() / 2,
                    graphics.guiHeight() / 2,
                    DefaultTooltipPositioner.INSTANCE,
                    null
                )

                // TODO this buffers input
                while (Vibrancy.debugReloadSelectedLight.consumeClick()) {
                    light.collectDirty = true
                    light.updateDirty = true
                }
            }
        } else if (SkyLight.isRendered) {
            val lookAngle = Minecraft.getInstance().cameraEntity?.lookAngle?.toVector3f()

            if (lookAngle != null && SkyLight.lightDirection.dot(lookAngle) > 0.98f) {
                graphics.tooltip(
                    Minecraft.getInstance().font,
                    buildList {
                        add(line("Sky Light"))
                        add(line("- Direction: ${SkyLight.lightDirection.toString(numberFormat)}"))
                        add(line("- Color: ${SkyLight.lightColor.xyz(Vector3f()).mul(SkyLight.lightColor.w).toString(numberFormat)}"))

                        add(line("Shadow Map:"))
                        add(ShadowMapTooltipComponent(SkyLight.shadowMap.solid.colorTextureView!!, 256))
                    },
                    graphics.guiWidth() / 2,
                    graphics.guiHeight() / 2,
                    DefaultTooltipPositioner.INSTANCE,
                    null
                )
            }
        }
    }
}