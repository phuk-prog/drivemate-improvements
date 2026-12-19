#version 300 es
layout(location=0) in vec3 a;
uniform mat4 u_m; uniform vec2 u_view; uniform float u_w[16]; uniform vec4 u_col[16]; uniform float u_alpha;
layout(location=1) in float a_along; out highp float v_along; out vec4 v_c; out float v_size; out highp vec2 v_local; flat out highp int v_slot;
void main(){ v_along=a_along; int slot=int(a.z); v_local=a.xy; v_slot=slot; vec4 q=u_m*vec4(a.xy,0.0,1.0); v_c=u_col[slot]; v_c.a*=u_alpha; v_size=u_w[slot]+2.0;
  if(u_w[slot]<=0.0||q.w<0.05){gl_Position=vec4(2.0,2.0,2.0,1.0);gl_PointSize=1.0;return;}
  gl_Position=q; gl_PointSize=v_size; }
