package net.typho.vibrancy

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.client.KeyMapping

object VibrancyInit : ClientModInitializer {
    @JvmField
    val debugReloadSelectedLight = KeyMappingHelper.registerKeyMapping(KeyMapping(
        "key.vibrancy.debug.reload_selected_light",
        InputConstants.KEY_F8,
        KeyMapping.Category.DEBUG
    ))

    @JvmField
    val entityIdRenderStateKey = RenderStateDataKey.create<Int> { "vibrancy:entity_id" }

    override fun onInitializeClient() {
        LevelRenderEvents.START_MAIN.register {
            Vibrancy.onRenderStartMain()
        }
        LevelRenderEvents.END_EXTRACTION.register {
            Vibrancy.onRenderEndExtraction()
        }
        LevelRenderEvents.END_MAIN.register {
            Vibrancy.onRenderEndMain()
        }
        LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register {
            Vibrancy.onRenderAfterOpaqueTerrain()
        }
        // AFTER_TRANSLUCENT_FEATURES runs before said features are actually rendered so we inject here
        LevelRenderEvents.BEFORE_GIZMOS.register {
            Vibrancy.onRenderAfterEntitiesRendered()
        }
    }
}