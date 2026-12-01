#version 330 core

#moj_import <vibrancy:shadow_map.glsl>
#moj_import <sodium:globals.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform vec3 u_RelativeOffset;
uniform uint u_Face;

flat out float v_AlphaCutoff;
out vec3 v_RelativePos;
out vec2 v_TexCoord;
out vec4 v_Color;

void main() {
    float lightRadius = 16.0; // TODO
    vec3 lightOffset = vec3(0.5); // TODO

    vec3 dir = Position + u_RelativeOffset - lightOffset;
    vec2 coords = faceAndDirectionToShadowCoords(dir, u_Face);
    float distance = faceAndDirectionToDistance(dir, u_Face) / lightRadius;

    gl_Position = vec4(faceRelativeToAbsolute(coords, u_Face), distance * 2 - 1, 1);
    v_AlphaCutoff = 0.1;
    v_RelativePos = dir;
    v_TexCoord = UV0;
    v_Color = Color;
}