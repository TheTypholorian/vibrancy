#version 330 core

#moj_import <vibrancy:fog.glsl>
#moj_import <sodium:globals.glsl>
#moj_import <vibrancy:pixel_alignment.glsl>
#moj_import <vibrancy:shadow_map.glsl>

in vec3 v_Position;
in vec2 v_TexCoord;
in vec4 v_Color;
in vec2 v_FragDistance;

uniform sampler2D u_BlockTex;
uniform sampler3D u_LightTex;

out vec4 fragColor;

void main() {
    vec4 color = texture(u_BlockTex, v_TexCoord) * vec4(texture(u_LightTex, (v_Position + 1.0) / 18.0).rgb, 1.0) * v_Color;
    fragColor = vec4(color.rgb * color.a * vibrancyFog(v_FragDistance, u_EnvironmentFog, u_RenderFog), 0);
}