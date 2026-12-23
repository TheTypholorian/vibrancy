#version 330 core

#moj_import <vibrancy:shadow_map.glsl>
#moj_import <sodium:globals.glsl>
#moj_import <sodium:chunk_vertex.glsl>
#moj_import <sodium:chunk_material.glsl>
#moj_import <vibrancy:raytraced_light_info.glsl>

in vec3 a_Normal;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform ivec3 u_RegionOffset;
    uniform uint u_Face;
};
#else
uniform ivec3 u_RegionOffset;
uniform uint u_Face;
#endif

flat out float v_AlphaCutoff;
out vec2 v_TexCoord;
out vec4 v_Color;

uvec3 _get_relative_chunk_coord(uint pos) {
    // Packing scheme is defined by LocalSectionIndex
    return uvec3(pos) >> uvec3(5u, 0u, 2u) & uvec3(7u, 3u, 7u);
}

vec3 _get_draw_translation(uint pos) {
    return _get_relative_chunk_coord(pos) * vec3(16.0);
}

void main() {
    _vert_init();

    vec3 dir = _vert_position + _get_draw_translation(_draw_id) + u_RegionOffset - u_LightOffset;
    vec3 coords = faceAndDirectionToShadowCoords(dir, u_Face);
    float distance = faceAndDirectionToDistance(dir, u_Face) / u_LightRadius;

    gl_Position = vec4(coords.xy, distance * coords.z, coords.z);
    v_AlphaCutoff = _material_alpha_cutoff(_material_params);
    v_TexCoord = (_vert_tex_diffuse_coord_bias * u_TexCoordShrink) + _vert_tex_diffuse_coord;
    v_Color = _vert_color;
}