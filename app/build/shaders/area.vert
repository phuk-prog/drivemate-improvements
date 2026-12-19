#version 300 es
layout(location=0) in vec3 a;
uniform mat4 u_m; uniform vec4 u_area[4]; uniform float u_alpha;
out vec4 v_c;
void main(){ gl_Position=u_m*vec4(a.xy,0.0,1.0); vec4 c=u_area[int(a.z)]; v_c=vec4(c.rgb,c.a*u_alpha); }
