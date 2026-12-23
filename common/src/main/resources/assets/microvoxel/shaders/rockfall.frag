#version 330 core
uniform sampler2D Atlas;
in vec2 uv;
in float shade;
out vec4 color;
void main() {
    vec4 tex=texture(Atlas,uv);
    if(tex.a<0.1) discard;
    color=vec4(tex.rgb*shade,tex.a);
}
