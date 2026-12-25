#version 330 core

#moj_import <vibrancy:shadow_map.glsl>
#moj_import <vibrancy:sky_light.glsl>
#moj_import <sodium:globals.glsl>
#moj_import <sodium:chunk_vertex.glsl>
#moj_import <vibrancy:clipping.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform mat4 u_SkyMatrix;
    uniform vec3 u_LightOffset;
};
#else
uniform mat4 u_SkyMatrix;
uniform vec3 u_LightOffset;
#endif

flat out float v_AlphaCutoff;
out vec2 v_TexCoord;
#ifndef DEPTH_ONLY
out vec4 v_Color;
#endif

void main() {
    vec4 coords = u_SkyMatrix * vec4(Position, 1.0);
    gl_Position = vec4(skyLightFisheye(coords.xyz), 1);
    gl_Position.z = convertSignedDepth(gl_Position.z);
    v_AlphaCutoff = 0.1;
    v_TexCoord = UV0;
    #ifndef DEPTH_ONLY
    v_Color = Color;
    #endif
}