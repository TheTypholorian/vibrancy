#version 330 core

#moj_import <vibrancy:pixel_alignment.glsl>
#moj_import <vibrancy:shadow_map.glsl>
#moj_import <vibrancy:raytraced_light_info.glsl>

in vec3 v_Position;
in vec2 v_TexCoord;
in vec4 v_Color;
in vec3 v_Normal;

uniform sampler2D u_BlockTex;
uniform sampler2D u_MaterialTex;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform vec3 u_CameraPos;
};
#else
uniform vec3 u_CameraPos;
#endif

uniform sampler2D u_ShadowTex;
uniform sampler2D u_DynamicShadowTex;
uniform sampler2D u_TranslucentColorTex;
uniform sampler2D u_TranslucentDepthTex;

out vec4 fragColor;

void main() {
    vec2 atlasSize = textureSize(u_BlockTex, 0);
    vec3 alignedPosition = alignPixel(ivec2(atlasSize), v_TexCoord, v_Position);

    vec3 fragToLight = -alignedPosition;
    float fragToLightDistance = length(alignedPosition);
    vec3 cameraToFrag = alignedPosition - u_CameraPos;
    vec3 reflected = normalize(reflect(cameraToFrag, v_Normal)) * fragToLightDistance;
    float specularDistance = distance(fragToLight, reflected);
    float specularMultiplier = 0.5 + 2 * exp(-specularDistance) * texture(u_MaterialTex, v_TexCoord).r;

    vec4 color = vec4(clamp(1 - fragToLightDistance / u_LightRadius, 0.0, 1.0) * max(0, dot(v_Normal, normalize(-v_Position))) * specularMultiplier * u_LightColor * 3 /* TODO */, 1) * texture(u_BlockTex, v_TexCoord) * v_Color;

    uint face = directionToFace(alignedPosition);
    vec3 coords = faceAndDirectionToShadowCoords(alignedPosition, face);
    vec2 ndcCoords = coords.xy / coords.z;
    float self = faceAndDirectionToDistance(alignedPosition, face);

    ndcCoords = (ndcCoords + 1) * 0.5;
    ndcCoords.x = (ndcCoords.x + float(face)) / 6.0;

    // branchless and discardless
    color.a *= step(self, texture(u_ShadowTex, ndcCoords).r * u_LightRadius);
    //color.a *= step(self, texture(u_DynamicShadowTex, ndcCoords).r * u_LightRadius);

    //vec4 tint = mix(texture(u_TranslucentColorTex, ndcCoords), vec4(1.0, 1.0, 1.0, 0.0), step(self, texture(u_TranslucentDepthTex, ndcCoords).r * u_LightRadius));
    //color.rgb = mix(color.rgb * tint.rgb, color.rgb, tint.a);

    fragColor = vec4(color.rgb * color.a, 0);
}