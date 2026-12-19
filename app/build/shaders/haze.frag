#version 300 es
precision mediump float;
uniform vec3 u_col; in float v_a; out vec4 colour; void main(){ colour=vec4(u_col,v_a); }
