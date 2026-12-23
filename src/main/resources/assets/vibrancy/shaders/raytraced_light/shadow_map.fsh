#version 330 core

flat in float g_AlphaCutoff;
in vec2 g_TexCoord;
in vec4 g_Color;

uniform sampler2D u_BlockTex;

out vec4 fragColor;

void main() {
    fragColor = texture(u_BlockTex, g_TexCoord) * g_Color;

    if (fragColor.a < g_AlphaCutoff) {
        discard;
    }
}