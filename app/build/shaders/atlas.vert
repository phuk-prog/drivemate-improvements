#version 300 es
layout(location=0) in vec2 p; layout(location=1) in vec2 uv; layout(location=2) in float a; layout(location=3) in float mode;
out vec2 v_uv; out float v_a; flat out mediump float v_mode; void main(){ gl_Position=vec4(p,0.0,1.0); v_uv=uv; v_a=a; v_mode=mode; }
