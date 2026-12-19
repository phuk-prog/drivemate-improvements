#version 300 es
layout(location=0) in vec2 p; layout(location=1) in float a; out float v_a;
void main(){ gl_Position=vec4(p,0.0,1.0); v_a=a; }
