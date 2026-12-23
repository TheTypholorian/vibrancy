#version 330 core

#moj_import <vibrancy:pixel_alignment.glsl>
#moj_import <vibrancy:shadow_map.glsl>

in vec3 v_ShadowPosition;
in vec2 v_TexCoord;
in vec4 v_Color;
in vec3 v_Normal;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform mat4 u_SkyMat;
    uniform vec3 u_WorldOffset;
    uniform vec3 u_LightOffset;
    uniform vec3 u_LightDir;
    uniform vec4 u_LightColor;
};
#else
uniform vec3 u_LightDir;
uniform vec4 u_LightColor;
#endif

uniform sampler2D u_BlockTex;
uniform sampler2D u_ShadowTex;
uniform sampler2D u_TranslucentColorTex;
uniform sampler2D u_TranslucentDepthTex;

out vec4 fragColor;

void main() {
    float zOffset = 1e-3; // TODO

    vec2 atlasSize = textureSize(u_BlockTex, 0);
    vec3 alignedPosition = alignPixel(ivec2(atlasSize), v_TexCoord, v_ShadowPosition);

    vec4 color = max(0, dot(v_Normal, u_LightDir)) * u_LightColor * texture(u_BlockTex, v_TexCoord) * v_Color;

    float solidShadow = texture(u_ShadowTex, alignedPosition.xy).r;

    if (solidShadow < alignedPosition.z - zOffset) {
        discard;
    }

    float translucentShadow = texture(u_TranslucentDepthTex, alignedPosition.xy).r;

    if (translucentShadow < alignedPosition.z - zOffset) {
        vec4 tint = texture(u_TranslucentColorTex, alignedPosition.xy);

        color.rgb = mix(color.rgb * tint.rgb, color.rgb, tint.a);
    }

    fragColor = vec4(color.rgb * color.a, 0);
}