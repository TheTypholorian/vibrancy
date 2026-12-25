#version 330 core

#moj_import <vibrancy:fog.glsl>
#moj_import <sodium:globals.glsl>
#moj_import <vibrancy:raytraced_light_info.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

#ifdef VULKAN
layout(push_constant) uniform PC {
    uniform vec3 u_CameraPos;
};
#else
uniform vec3 u_CameraPos;
#endif

out vec3 v_Position;
out vec2 v_TexCoord;
out vec4 v_Color;
out vec3 v_Normal;
out vec2 v_FragDistance;

void main() {
    gl_Position = u_ProjectionMatrix * u_ModelViewMatrix * vec4(Position, 1.0);
    v_Position = Position + u_CameraPos - u_LightOffset + Normal * 1e-3; // TODO
    v_TexCoord = UV0;
    v_Color = Color;
    v_Normal = Normal;
    v_FragDistance = getFragDistance(Position);
}