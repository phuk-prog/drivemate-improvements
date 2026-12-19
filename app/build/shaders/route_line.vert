#version 300 es
layout(location=0) in vec2 p; layout(location=1) in vec2 o; layout(location=2) in vec2 sk;
uniform mat4 u_m; uniform vec2 u_view; uniform float u_w[16]; uniform vec4 u_col[16]; uniform float u_alpha;
layout(location=3) in float a_along; out highp float v_along; out vec4 v_c; out float v_edge; out float v_hw; out highp vec2 v_local; flat out highp int v_slot;
void main(){ v_along=a_along;
  int slot=int(sk.y); float hw=u_w[slot]*0.5; v_local=p; v_slot=slot;
  vec4 a=u_m*vec4(p,0.0,1.0); vec4 b=u_m*vec4(o,0.0,1.0);
  bool first=p.x<o.x||(p.x==o.x&&p.y<o.y);
  v_c=u_col[slot]; v_c.a*=u_alpha; v_edge=first?-sk.x:sk.x; v_hw=hw;
  if(hw<=0.0||a.w<0.05||b.w<0.05){gl_Position=vec4(2.0,2.0,2.0,1.0);return;}
  vec2 half_=u_view*0.5; vec2 sa=a.xy/a.w*half_; vec2 sb=b.xy/b.w*half_;
  vec2 d=sa-sb; float len=length(d); d=len<1e-4?vec2(1.0,0.0):d/len;
  vec2 n=vec2(-d.y,d.x);
  sa+=n*sk.x*(hw+1.0)+d;
  gl_Position=vec4(sa/half_*a.w,a.z,a.w);
}
