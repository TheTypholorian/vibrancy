#version 330 core

#moj_import <vibrancy:shadow_map.glsl>
#moj_import <vibrancy:raytraced_light_info.glsl>
#moj_import <vibrancy:clipping.glsl>

layout(triangles) in;
layout(triangle_strip, max_vertices = 18) out;

flat in float v_AlphaCutoff[];
in vec2 v_TexCoord[];
#ifndef DEPTH_ONLY
in vec4 v_Color[];
#endif

flat out float g_AlphaCutoff;
out vec2 g_TexCoord;
#ifndef DEPTH_ONLY
out vec4 g_Color;
#endif

void main() {
    for (int face = 0; face < 6; face++) {
        gl_Layer = face;

        for (int i = 0; i < 3; i++) {
            vec3 coords = faceAndDirectionToShadowCoords(gl_in[i].gl_Position.xyz, face);
            gl_Position = vec4(coords.xy, convertUnsignedDepth(coords.z * coords.z / u_LightRadius), coords.z);
            g_AlphaCutoff = v_AlphaCutoff[i];
            g_TexCoord = v_TexCoord[i];
            #ifndef DEPTH_ONLY
            g_Color = v_Color[i];
            #endif

            EmitVertex();
        }

        EndPrimitive();
    }
}