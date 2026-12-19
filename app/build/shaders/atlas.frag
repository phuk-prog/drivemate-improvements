#version 300 es
precision mediump float;
uniform sampler2D u_tex; in vec2 v_uv; in float v_a; flat in mediump float v_mode; out vec4 colour;
void main(){ vec4 s=texture(u_tex,v_uv); float d=s.r; float aa=clamp(fwidth(d)*0.5,0.015,0.15); if(v_mode<0.5){colour=s*v_a;return;} bool night=v_mode>2.5; bool secondary=v_mode==2.0||v_mode==4.0; vec3 fg=night?(secondary?vec3(0.788,0.839,0.871):vec3(0.933,0.957,0.973)):(secondary?vec3(0.290,0.345,0.384):vec3(0.122,0.176,0.220)); vec3 halo=night?vec3(0.078,0.153,0.216):vec3(0.973,0.980,0.969); float ink=smoothstep(0.5-aa,0.5+aa,d); float h=smoothstep(0.3125-aa,0.3125+aa,d)*0.95*(1.0-ink); colour=vec4(fg*ink+halo*h,ink+h)*v_a; }
