#version 300 es
precision mediump float;
in highp float v_along; uniform highp float u_progress; in vec4 v_c; in float v_size; out vec4 colour;
in highp vec2 v_local; flat in highp int v_slot; uniform highp vec4 u_hide; uniform highp int u_hideMask;
void main(){ if(v_along<u_progress) discard; if(u_hideMask!=0&&((u_hideMask>>v_slot)&1)==1&&v_local.x>=u_hide.x&&v_local.x<=u_hide.z&&v_local.y>=u_hide.y&&v_local.y<=u_hide.w) discard; float r=length(gl_PointCoord-vec2(0.5))*v_size; float k=clamp(v_size*0.5-0.5-r+0.5,0.0,1.0); if(k<=0.0) discard; colour=vec4(v_c.rgb,v_c.a*k); }
