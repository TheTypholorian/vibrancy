package net.typho.vibrancy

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
import net.typho.vibrancy.debug.ShadowMapTooltipComponent
import net.typho.vibrancy.storage.BlockLight
import net.typho.vibrancy.util.ShadowMap
import org.joml.Vector3f
import java.text.NumberFormat

object VibrancyDebugInfo : DebugScreenEntry {
    override fun display(
        displayer: DebugScreenDisplayer,
        serverOrClientLevel: Level?,
        clientChunk: LevelChunk?,
        serverChunk: LevelChunk?
    ) {
        val allBlockLightStorages = Vibrancy.allBlockLightStorages()

        val group = Vibrancy.id("group")
        val numBlockLights = allBlockLightStorages.sumOf { it.sections.sumOf { it.lights.size } }
        val numberFormat = NumberFormat.getInstance()
        numberFormat.setMaximumFractionDigits(2)

        fun checkCount(type: String, `actual`: Int, expected: Int) {
            if (actual == expected) {
                displayer.addToGroup(group, "- $type: $actual")
            } else {
                displayer.addToGroup(group, "- ${ChatFormatting.RED}${ChatFormatting.BOLD}$type: $actual (Expected $expected! This is a problem, please report it)")
            }
        }

        displayer.addToGroup(group, "${ChatFormatting.BOLD}Vibrancy")
        displayer.addToGroup(group, "- Sections (this frame): ${Vibrancy.sectionsChangedThisFrame}")

        displayer.addToGroup(group, "${ChatFormatting.UNDERLINE}Point Lights")
        val avgCollects = allBlockLightStorages.flatMap { it.sections.flatMap { it.lights.values.map { it.numCollects } } }.average()
        val avgGenerates = allBlockLightStorages.flatMap { it.sections.flatMap { it.lights.values.map { it.numGenerates } } }.average()
        displayer.addToGroup(group, "- Collected (this frame): ${allBlockLightStorages.sumOf { it.lightsCollected }} (avg. ${numberFormat.format(avgCollects)})")
        displayer.addToGroup(group, "- Generated (this frame): ${allBlockLightStorages.sumOf { it.lightsUpdated }} (avg. ${numberFormat.format(avgGenerates)})")
        displayer.addToGroup(group, "- Rendered: ${allBlockLightStorages.sumOf { it.lightsRendered }}/$numBlockLights")

        displayer.addToGroup(group, "${ChatFormatting.UNDERLINE}Sky Light")

        if (SkyLight.isRendered) {
            displayer.addToGroup(group, "- Light direction: ${SkyLight.lightDirection.toString(numberFormat)}")
            displayer.addToGroup(group, "- Light color: ${SkyLight.lightColor.xyz(Vector3f()).mul(SkyLight.lightColor.w).toString(numberFormat)}")
        } else {
            displayer.addToGroup(group, "- Not rendered")
        }

        displayer.addToGroup(group, "${ChatFormatting.UNDERLINE}Memory Usage")

        checkCount("Block lights", BlockLight.count, numBlockLights)
        checkCount("Block light batches", BlockLight.BatchGroup.count, allBlockLightStorages.sumOf { it.sections.sumOf { it.lights.values.sumOf { it.batches.size } } })
        checkCount("Shadow maps", ShadowMap.count, numBlockLights + SkyLight.NUM_SHADOW_MAPS)
        checkCount("Translucent shadow map textures", ShadowMap.translucentCount, allBlockLightStorages.sumOf { it.sections.sumOf { it.lights.values.sumOf { if (it.shadowMap.translucentTexture == null) 0 else 1 } } } + (if (SkyLight.shadowMap.translucentTexture == null) 0 else 1))
    }

    @JvmStatic
    fun displayExtra(graphics: GuiGraphicsExtractor) {
        val hitResult = Minecraft.getInstance().hitResult

        if (hitResult?.type == HitResult.Type.BLOCK) {
            hitResult as BlockHitResult
            val light = Vibrancy.getBlockLightAt(hitResult.blockPos)

            if (light != null) {
                fun line(text: Component) = ClientTooltipComponent.create(text.visualOrderText)

                fun line(text: String) = line(Component.literal(text))

                graphics.tooltip(
                    Minecraft.getInstance().font,
                    buildList {
                        add(line("Point Light at x=${light.pos.x}, y=${light.pos.y}, z=${light.pos.z}"))
                        add(line(Component.literal("- Block: ").append(light.state.block.name)))
                        add(line("- Crosses ${light.sections.size} region(s), ${light.sections.values.sumOf { it.size }} section(s)"))
                        add(line("- Collected ${light.numCollects} times${if (light.collectDirty) " (dirty)" else ""}"))
                        add(line("- Generated ${light.numGenerates} times${if (light.generateDirty) " (dirty)" else ""}"))

                        if (light.animatedTextures.isNotEmpty()) {
                            add(line("- ${light.animatedTextures.size} animated texture(s)"))
                        }

                        add(line("Shadow Map:"))
                        add(ShadowMapTooltipComponent(light.shadowMap.solidDepthView, 0.25f))

                        val translucent = light.shadowMap.translucentTexture

                        if (translucent == null) {
                            add(line("No translucent shadow map"))
                        } else {
                            add(line("Translucent:"))
                            add(ShadowMapTooltipComponent(translucent.colorView, 0.25f))
                            add(ShadowMapTooltipComponent(translucent.depthView, 0.25f))
                        }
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