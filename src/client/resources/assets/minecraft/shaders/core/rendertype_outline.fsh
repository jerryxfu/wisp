#version 330
#extension GL_ARB_separate_shader_objects : require

// The game's own shader, except that the last line also uses the opacity of the outline's color. The game always
// gives that as fully visible, so nothing changes for what glows. Wisp uses it to let what is far away fade.

#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 texCoord0;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    if (color.a == 0.0) {
        discard;
    }
    fragColor = vec4(ColorModulator.rgb * vertexColor.rgb, ColorModulator.a * vertexColor.a);
}
