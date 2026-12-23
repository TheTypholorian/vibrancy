#version 330 core

#moj_import <vibrancy:shadow_map.glsl>
#moj_import <vibrancy:raytraced_light_info.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform vec3 u_CameraPos;
    uniform uint u_Face;
};
#else
uniform vec3 u_CameraPos;
uniform uint u_Face;
#endif

flat out float v_AlphaCutoff;
out vec2 v_TexCoord;
out vec4 v_Color;

void main() {
    vec3 dir = Position + u_CameraPos - u_LightOffset;
    vec3 coords = faceAndDirectionToShadowCoords(dir, u_Face);
    float distance = faceAndDirectionToDistance(dir, u_Face) / u_LightRadius;

    gl_Position = vec4(coords.xy, distance * coords.z, coords.z);
    v_AlphaCutoff = 0.1;
    v_TexCoord = UV0;
    v_Color = Color;
}