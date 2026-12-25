#version 330 core

#moj_import <vibrancy:shadow_map.glsl>
#moj_import <vibrancy:sky_light.glsl>
#moj_import <sodium:globals.glsl>
#moj_import <sodium:chunk_vertex.glsl>
#moj_import <sodium:chunk_material.glsl>
#moj_import <vibrancy:clipping.glsl>

in vec3 a_Normal;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform mat4 u_SkyMatrix;
    uniform vec3 u_LightOffset;
};
#else
uniform mat4 u_SkyMatrix;
uniform vec3 u_LightOffset;
#endif

flat out float v_AlphaCutoff;
flat out uint v_Material;
out vec2 v_TexCoord;
#ifndef DEPTH_ONLY
out vec4 v_Color;
#endif

uvec3 _get_relative_chunk_coord(uint pos) {
    // Packing scheme is defined by LocalSectionIndex
    return uvec3(pos) >> uvec3(5u, 0u, 2u) & uvec3(7u, 3u, 7u);
}

vec3 _get_draw_translation(uint pos) {
    return _get_relative_chunk_coord(pos) * vec3(16.0);
}

void main() {
    _vert_init();

    vec4 coords = u_SkyMatrix * vec4(_vert_position + _get_draw_translation(_draw_id) + u_LightOffset, 1.0);
    gl_Position = vec4(skyLightFisheye(coords.xyz), 1);
    gl_Position.z = convertSignedDepth(gl_Position.z);
    v_AlphaCutoff = _material_alpha_cutoff(_material_params);
    v_TexCoord = (_vert_tex_diffuse_coord_bias * u_TexCoordShrink) + _vert_tex_diffuse_coord;
    #ifndef DEPTH_ONLY
    v_Color = _vert_color;
    #endif
}