#version 330 core

#moj_import <vibrancy:fog.glsl>
#moj_import <sodium:globals.glsl>
#moj_import <vibrancy:pixel_alignment.glsl>
#moj_import <vibrancy:shadow_map.glsl>
#moj_import <vibrancy:raytraced_light_info.glsl>

in vec3 v_Position;
in vec2 v_TexCoord;
in vec4 v_Color;
in vec3 v_Normal;
in vec2 v_FragDistance;

uniform sampler2D u_BlockTex;
uniform sampler2D u_MaterialTex;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform vec3 u_CameraPos;
};
#else
uniform vec3 u_CameraPos;
#endif

uniform samplerCube u_ShadowMap;
uniform samplerCube u_ShadowMapTranslucentColor;
uniform samplerCube u_ShadowMapTranslucentDepth;

#ifdef DYNAMIC
uniform samplerCube u_DynamicShadowMap;
#endif

out vec4 fragColor;

void main() {
    vec2 atlasSize = textureSize(u_BlockTex, 0);
    vec3 alignedPosition = alignPixel(ivec2(atlasSize), v_TexCoord, v_Position);

    vec3 fragToLight = -alignedPosition;
    float fragToLightDistance = length(alignedPosition);
    vec3 cameraToFrag = alignedPosition - u_CameraPos;
    vec3 reflected = normalize(reflect(cameraToFrag, v_Normal)) * fragToLightDistance;
    float specularDistance = distance(fragToLight, reflected);
    float specularMultiplier = 0.5 + 3 * exp(-specularDistance) * texture(u_MaterialTex, v_TexCoord).r;

    vec4 color = vec4(clamp(1 - fragToLightDistance / u_LightRadius, 0.0, 1.0) * max(0, dot(v_Normal, normalize(-v_Position))) * specularMultiplier * u_LightColor, 1) * texture(u_BlockTex, v_TexCoord) * v_Color;

    float self = directionToDistance(alignedPosition);

    // branchless and discardless
    color.a *= step(self, texture(u_ShadowMap, alignedPosition).r * u_LightRadius);
    vec4 tint = mix(texture(u_ShadowMapTranslucentColor, alignedPosition), vec4(1.0, 1.0, 1.0, 0.0), step(self, texture(u_ShadowMapTranslucentDepth, alignedPosition).r * u_LightRadius));
    color.rgb = mix(color.rgb * tint.rgb, color.rgb, tint.a);

    #ifdef DYNAMIC
    color.a *= step(self, texture(u_DynamicShadowMap, alignedPosition).r * u_LightRadius);
    #endif

    fragColor = vec4(color.rgb * color.a * vibrancyFog(v_FragDistance, u_EnvironmentFog, u_RenderFog), 0);
}