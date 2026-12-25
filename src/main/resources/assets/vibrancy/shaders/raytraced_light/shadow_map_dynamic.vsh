#version 330 core

#moj_import <vibrancy:shadow_map.glsl>
#moj_import <vibrancy:raytraced_light_info.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform vec3 u_CameraPos;
};
#else
uniform vec3 u_CameraPos;
#endif

flat out float v_AlphaCutoff;
out vec2 v_TexCoord;
#ifndef DEPTH_ONLY
out vec4 v_Color;
#endif

void main() {
    vec3 dir = Position + u_CameraPos - u_LightOffset;

    gl_Position = vec4(dir, 0.0);
    v_AlphaCutoff = 0.1;
    v_TexCoord = UV0;
    #ifndef DEPTH_ONLY
    v_Color = Color;
    #endif
}