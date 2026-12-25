#version 330 core

#moj_import <vibrancy:fog.glsl>
#moj_import <sodium:globals.glsl>
#moj_import <vibrancy:pixel_alignment.glsl>
#moj_import <vibrancy:shadow_map.glsl>

in vec3 v_ShadowPosition;
in vec2 v_TexCoord;
in vec4 v_Color;
in vec3 v_Normal;
in vec2 v_FragDistance;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform mat4 u_SkyMatrix;
    uniform vec3 u_LightDir;
    uniform vec4 u_LightColor;
    uniform vec3 u_LightOffset;
};
#else
uniform vec3 u_LightDir;
uniform vec4 u_LightColor;
#endif

uniform sampler2D u_BlockTex;
uniform sampler2D u_ShadowMap;
uniform sampler2D u_ShadowMapTranslucentColor;
uniform sampler2D u_ShadowMapTranslucentDepth;

out vec4 fragColor;

void main() {
    float zOffset = 1e-3; // TODO

    vec2 atlasSize = textureSize(u_BlockTex, 0);
    vec3 alignedPosition = alignPixel(ivec2(atlasSize), v_TexCoord, v_ShadowPosition);

    vec4 color = max(0, dot(v_Normal, u_LightDir)) * u_LightColor * texture(u_BlockTex, v_TexCoord) * v_Color;

    // branchless and discardless
    color.a *= step(alignedPosition.z - zOffset, texture(u_ShadowMap, alignedPosition.xy).r);
    vec4 tint = mix(texture(u_ShadowMapTranslucentColor, alignedPosition.xy), vec4(1.0, 1.0, 1.0, 0.0), step(alignedPosition.z - zOffset, texture(u_ShadowMapTranslucentDepth, alignedPosition.xy).r));
    color.rgb = mix(color.rgb * tint.rgb, color.rgb, tint.a);

    fragColor = vec4(color.rgb * color.a * vibrancyFog(v_FragDistance, u_EnvironmentFog, u_RenderFog), 0);
}