package net.typho.vibrancy

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents

object VibrancyInit : ClientModInitializer {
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