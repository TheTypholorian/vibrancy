#moj_import <sodium:fog.glsl>

float vibrancyFog(vec2 fragDistance, vec2 environmentFog, vec2 renderFog) {
    return 1.0 - total_fog_value(fragDistance.y, fragDistance.x, environmentFog.x, environmentFog.y, renderFog.x, renderFog.y);
}