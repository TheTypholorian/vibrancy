#version 330 core

#moj_import <vibrancy:pixel_alignment.glsl>
#moj_import <vibrancy:shadow_map.glsl>

in vec3 v_Position;
in vec2 v_TexCoord;
in vec4 v_Color;
in vec3 v_Normal;

uniform sampler2D u_BlockTex;
uniform sampler2D u_MaterialTex;

uniform vec3 u_CameraPos;

uniform uint u_UseTranslucency;
uniform uint u_UseDynamic;
uniform uint u_IsSelected;

uniform sampler2D u_ShadowTex;
uniform sampler2D u_TranslucentColorTex;
uniform sampler2D u_TranslucentDepthTex;
uniform sampler2D u_DynamicShadowTex;

out vec4 fragColor;

void main() {
    float lightRadius = 16.0; // TODO
    vec3 lightColor = vec3(1, 0.86, 0.6); // TODO

    vec2 atlasSize = textureSize(u_BlockTex, 0);
    vec3 alignedPosition = alignPixel(ivec2(atlasSize), v_TexCoord, v_Position);

    vec3 fragToLight = -alignedPosition;
    float fragToLightDistance = length(alignedPosition);
    vec3 cameraToFrag = alignedPosition - u_CameraPos;
    vec3 reflected = normalize(reflect(cameraToFrag, v_Normal)) * fragToLightDistance;
    float specularDistance = distance(fragToLight, reflected);
    float specularMultiplier = 0.5 + 2 * exp(-specularDistance) * texture(u_MaterialTex, v_TexCoord).r;

    vec4 color = vec4(clamp(1 - fragToLightDistance / lightRadius, 0.0, 1.0) * max(0, dot(v_Normal, normalize(-v_Position))) * specularMultiplier * lightColor, 1) * texture(u_BlockTex, v_TexCoord) * v_Color;

    uint face = directionToFace(alignedPosition);
    vec2 coords = faceAndDirectionToShadowCoords(alignedPosition, face);
    float self = faceAndDirectionToDistance(alignedPosition, face);

    coords = (coords + 1) * 0.5;
    coords.x = (coords.x + float(face)) / 6.0;

    float solidShadow = texture(u_ShadowTex, coords).r * lightRadius;

    if (solidShadow < self) {
        if (u_IsSelected == 1u) {
            color = vec4(1, 0, 0, 1);
        } else {
            discard;
        }
    }

    if (u_UseDynamic == 1u) {
        float dynamicShadow = texture(u_DynamicShadowTex, coords).r * lightRadius;

        if (dynamicShadow < self) {
            if (u_IsSelected == 1u) {
                color = vec4(0, 1, 0, 1);
            } else {
                discard;
            }
        }
    }

    if (u_UseTranslucency == 1u) {
        float translucentShadow = texture(u_TranslucentDepthTex, coords).r * lightRadius;

        if (translucentShadow < self) {
            vec4 tint = texture(u_TranslucentColorTex, coords);

            color.rgb = mix(color.rgb * tint.rgb, color.rgb, tint.a);
        }
    }

    fragColor = vec4(color.rgb * color.a, 0);
}