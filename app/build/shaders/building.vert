#version 300 es
layout(location=0) in vec4 a;
uniform mat4 u_m; uniform float u_lift; uniform float u_depth; uniform float u_anchorY; uniform vec4 u_col;
out vec4 v_c;
void main(){ vec4 q=u_m*vec4(a.xy,0.0,1.0); float dw=a.z*u_depth; q.y+=a.z*u_lift+u_anchorY*dw; q.z+=dw; q.w+=dw; gl_Position=q; float s=a.w/100.0; v_c=vec4(u_col.rgb*s,1.0); }
