#version 330 core

#moj_import <vibrancy:shadow_map.glsl>
#moj_import <vibrancy:raytraced_light_info.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform vec3 u_CameraPos;
uniform uint u_Face;

flat out float v_AlphaCutoff;
out vec3 v_RelativePos;
out vec2 v_TexCoord;
out vec4 v_Color;

void main() {
    vec3 dir = Position + u_CameraPos - u_LightOffset;
    vec2 coords = faceAndDirectionToShadowCoords(dir, u_Face);
    float distance = faceAndDirectionToDistance(dir, u_Face) / u_LightRadius;

    gl_Position = vec4(faceRelativeToAbsolute(coords, u_Face), distance * 2 - 1, 1);
    v_AlphaCutoff = 0.1;
    v_RelativePos = dir;
    v_TexCoord = UV0;
    v_Color = Color;
}