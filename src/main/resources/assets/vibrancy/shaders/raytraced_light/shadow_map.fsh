#version 330 core

flat in float g_AlphaCutoff;
in vec2 g_TexCoord;

#ifndef DEPTH_ONLY
in vec4 g_Color;
#endif

uniform sampler2D u_BlockTex;

#ifndef DEPTH_ONLY
out vec4 fragColor;
#endif

void main() {
    #ifdef DEPTH_ONLY
    if (texture(u_BlockTex, g_TexCoord).a < g_AlphaCutoff) {
        discard;
    }
    #else
    fragColor = texture(u_BlockTex, g_TexCoord) * g_Color;

    if (fragColor.a < g_AlphaCutoff) {
        discard;
    }
    #endif
}