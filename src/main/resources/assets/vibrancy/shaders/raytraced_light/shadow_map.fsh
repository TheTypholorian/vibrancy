#version 330 core

flat in float v_AlphaCutoff;
in vec2 v_TexCoord;
in vec4 v_Color;

uniform sampler2D u_BlockTex;

out vec4 fragColor;

void main() {
    fragColor = texture(u_BlockTex, v_TexCoord) * v_Color;

    if (fragColor.a < v_AlphaCutoff) {
        discard;
    }
}