#version 330 core

#moj_import <vibrancy:fog.glsl>
#moj_import <sodium:globals.glsl>
#moj_import <vibrancy:pixel_alignment.glsl>
#moj_import <vibrancy:shadow_map.glsl>

in vec3 v_Position;
in vec3 v_WorldPosition;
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
uniform sampler2D u_MaterialTex;

uniform sampler2D u_ShadowMap;
uniform sampler2D u_ShadowMapTranslucentColor;
uniform sampler2D u_ShadowMapTranslucentDepth;

out vec4 fragColor;

void main() {
    float zOffset = 1e-3; // TODO

    vec2 atlasSize = textureSize(u_BlockTex, 0);
    vec3 alignedPosition = alignPixel(ivec2(atlasSize), v_TexCoord, v_Position);
    vec3 alignedWorldPosition = alignPixel(ivec2(atlasSize), v_TexCoord, v_WorldPosition);

    vec3 reflected = normalize(reflect(alignedWorldPosition, v_Normal));
    float specularDistance = distance(u_LightDir, reflected);
    float specularMultiplier = 0.5 + 2 * exp(-specularDistance * 4) * texture(u_MaterialTex, v_TexCoord).r;

    vec4 color = max(0, dot(v_Normal, u_LightDir)) * u_LightColor * texture(u_BlockTex, v_TexCoord) * v_Color;
    color.a *= specularMultiplier;
    color.a *= step(alignedPosition.z - zOffset, texture(u_ShadowMap, alignedPosition.xy).r);

    if (texture(u_ShadowMapTranslucentDepth, alignedPosition.xy).r < alignedPosition.z - zOffset) {
        vec4 tint = texture(u_ShadowMapTranslucentColor, alignedPosition.xy);
        color.rgb *= tint.rgb * tint.a;
    }

    fragColor = vec4(color.rgb * color.a * vibrancyFog(v_FragDistance, u_EnvironmentFog, u_RenderFog), 0);
}