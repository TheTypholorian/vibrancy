#version 330 core

#moj_import <sodium:chunk_material.glsl>

flat in uint v_Material;
in vec2 v_TexCoord;
#ifndef DEPTH_ONLY
in vec4 v_Color;
#endif

uniform sampler2D u_BlockTex;

#ifndef DEPTH_ONLY
out vec4 fragColor;
#endif

void main() {
    #ifdef DEPTH_ONLY
    #ifdef ALPHA_DISCARD
    if (texture(u_BlockTex, v_TexCoord).a < _material_alpha_cutoff(v_Material)) {
        discard;
    }
    #endif
    #else
    fragColor = texture(u_BlockTex, v_TexCoord) * v_Color;

    #ifdef ALPHA_DISCARD
    if (fragColor.a < _material_alpha_cutoff(v_Material)) {
        discard;
    }
    #endif
    #endif
}