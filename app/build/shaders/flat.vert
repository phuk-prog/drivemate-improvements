#version 300 es
layout(location=0) in vec2 p; uniform vec2 u_view;
void main(){ gl_Position=vec4(p.x/u_view.x*2.0-1.0, 1.0-p.y/u_view.y*2.0, 0.0, 1.0); }
