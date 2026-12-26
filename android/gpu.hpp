// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "tools.hpp"
#include <GLES3/gl3.h>
#include <string>

namespace view3d {
struct Gpu {
    GLuint program=0, buffers[3]{};
    unsigned uploaded=0;
    int equipped=-1;
    std::vector<Cube> weapon;
    static GLuint compile(GLenum type,const char* src) {
        GLuint shader=glCreateShader(type);
        glShaderSource(shader,1,&src,nullptr);
        glCompileShader(shader);
        GLint ok;
        glGetShaderiv(shader,GL_COMPILE_STATUS,&ok);
        if(!ok) {
            char msg[512]{};
            glGetShaderInfoLog(shader,sizeof msg,nullptr,msg);
            throw std::runtime_error(msg);
        }
        return shader;
    }
    void init() {
        uploaded=0; equipped=-1;
        program=glCreateProgram();
        auto vs=compile(GL_VERTEX_SHADER,R"(#version 300 es
layout(location=0) in vec4 cube;
layout(location=1) in vec4 tint;
layout(location=2) in float shade;
layout(location=3) in uint mask;
uniform bool sky;
float occupied(vec3 offset){
    int bit=13+int(dot(offset,vec3(1,3,9)));
    return float((mask>>uint(bit))&1u);
}
uniform vec3 eye,forwardDir,rightDir,upDir;
uniform vec2 lens;
uniform float fall,grid;
uniform highp int pass;
uniform float day;
uniform mat3 pose;
uniform vec3 grip;
uniform vec4 lamp0,lamp1;
out vec3 color;
out vec3 ray;
out vec2 uv;
const vec2 corners[6]=vec2[6](vec2(0,0),vec2(1,0),vec2(1,1),vec2(0,0),vec2(1,1),vec2(0,1));
void main(){
    if(sky) {
        vec2 p=gl_VertexID==0?vec2(-1,-1):gl_VertexID==1?vec2(3,-1):vec2(-1,3);
        gl_Position=vec4(p,1,1);
        ray=forwardDir+rightDir*p.x/lens.x+upDir*p.y/lens.y;
        color=vec3(0);uv=vec2(0);return;
    }
    int face=pass==0 ? int((mask>>27u)&7u) : gl_VertexID/6;
    int a=face/2;
    vec3 n=vec3(0);
    n[a]=(face%2==0)?1.0:-1.0;
    uv=corners[gl_VertexID%6];
    if(face%2==1) uv.x=1.-uv.x;
    vec3 local=n*.5;
    local[(a+1)%3]=uv.x-.5;
    local[(a+2)%3]=uv.y-.5;
    vec3 pos=cube.xyz+local*cube.w-eye;
    if((mask & 0x80000000u)!=0u) pos.z-=fall;
    if(pass==2) {
        pos=grip+pose*((cube.xyz+local)*.031);
    }
    float z=dot(pos,forwardDir);
    gl_Position=vec4(vec2(dot(pos,rightDir),dot(pos,upDir))*lens,z*1.0001-.100005,z);
    vec3 side=vec3(0);
    side[(a+1)%3]=uv.x*2.-1.;
    vec3 other=2.*local-n-side;
    float occ=occupied(n+side)+occupied(n+other)+occupied(n+side+other);
    if(pass==2) n=pose*n;
    float diffuse=max(dot(n,vec3(-.54,.39,.75)),0.);
    vec3 ambient=vec3(.48,.59,.73)*(.91+.3*n.z);
    vec3 sun=vec3(.94,.72,.43)*diffuse*shade*shade;
    vec3 d0=(lamp0.xyz-pos-eye)/grid,d1=(lamp1.xyz-pos-eye)/grid;
    float glow=lamp0.w*max(0.,dot(n,d0))/pow(1.+dot(d0,d0)*.24,1.5)
              +lamp1.w*max(0.,dot(n,d1))/pow(1.+dot(d1,d1)*.24,1.5);
    if(pass==2) {
        sun=vec3(.85,.71,.56)*max(dot(n,normalize(vec3(-.6,.6,.7))),0.);
        glow=0.;
    }
    ambient*=mix(vec3(.18,.25,.42),vec3(1),day);
    sun*=mix(vec3(1.,.34,.16),vec3(1),day)*day;
    color=tint.bgr*(ambient+sun+vec3(.85,.45,.12)*glow)*(1.-.16*occ);
    if(distance(tint.bgr,vec3(1.,.804,.294))<.01) color=vec3(1.35,1.04,.54);
    ray=pos;
})");
        auto fs=compile(GL_FRAGMENT_SHADER,R"(#version 300 es
precision highp float;
in vec3 color;
in vec3 ray;
uniform bool sky;
uniform vec3 eye;
uniform float time,torch,grid;
uniform highp int pass;
uniform float day;
uniform vec3 forwardDir;
vec3 coast(vec3 d){
    float sun=max(0.,dot(d,normalize(vec3(-.54,.39,.75))));
    vec3 haze=vec3(.99,.823,.63);
    vec3 air=mix(haze,vec3(.27,.59,.79),smoothstep(-.05,.65,d.z));
    air+=vec3(1.,.75,.42)*(.45*pow(sun,12.)+pow(sun,850.));
    if(d.z>=-.0005 || eye.z<0.) return air;
    float depth=(eye.z/grid+.12)/(-d.z);
    vec2 p=eye.xy/grid+d.xy*depth;
    vec2 sea=vec2(dot(p,vec2(.8,-.6)),dot(p,vec2(.6,.8)));
    float drift=sin(sea.y*.65+time*.4)+sin(sea.x*.37-time*.2);
    float wave=sin(sea.x*2.1+drift+time)*.35+sin(sea.x*4.6+sea.y*.38-time*.76+drift)*.32
              +sin(sea.x*6.9-sea.y*.92+time*1.5)*.19;
    wave*=1.-smoothstep(45.,95.,depth);
    vec3 water=mix(vec3(.026,.235,.32),vec3(.15,.48,.56),.5+.45*wave);
    float glint=max(0.,dot(reflect(d,vec3(0,0,1)),vec3(-.54,.39,.75))+.065*wave);
    water+=vec3(.88,.7,.41)*pow(min(glint,1.),45.);
    return mix(water,haze,smoothstep(50.,210.,depth)*.96);
}
in vec2 uv;
out vec4 frag;
void main(){
    vec3 exposure=mix(vec3(.095,.16,.32),vec3(1.),day);
    exposure+=vec3(.39,.036,-.1)*4.*day*(1.-day);
    if(sky){frag=vec4(coast(normalize(ray))*exposure,1.);return;}
    vec2 edge=min(uv,1.-uv);
    vec3 lit=color*(.94+.06*smoothstep(0.,.032,min(edge.x,edge.y)));
    float cone=pass==2?0.:smoothstep(.88,.986,dot(normalize(ray),forwardDir));
    lit+=torch*cone*(color+vec3(.14)) * vec3(1.,.94,.76)/(1.+.008*dot(ray,ray)/(grid*grid));
    frag=vec4(mix(lit,vec3(.88,.83,.72)*exposure,smoothstep(8.,120.,length(ray)/grid)*.85),1.);
})");
        glAttachShader(program,vs); glAttachShader(program,fs);
        glLinkProgram(program);
        glDeleteShader(vs); glDeleteShader(fs);
        GLint ok;
        glGetProgramiv(program,GL_LINK_STATUS,&ok);
        if(!ok) {char msg[512]{}; glGetProgramInfoLog(program,sizeof msg,nullptr,msg); throw std::runtime_error(msg);}
        glGenBuffers(3,buffers);
        glEnable(GL_DEPTH_TEST);
        glEnable(GL_CULL_FACE);
        glClearColor(.073f,.17f,.235f,1);
    }
    void batch(int index,const Cube* data,int count,bool changed) {
        if(!count) return;
        glUniform1i(glGetUniformLocation(program,"pass"),index);
        glBindBuffer(GL_ARRAY_BUFFER,buffers[index]);
        if(changed) glBufferData(GL_ARRAY_BUFFER,count*sizeof(Cube),data,index?GL_STREAM_DRAW:GL_STATIC_DRAW);
        glVertexAttribPointer(0,4,GL_FLOAT,GL_FALSE,sizeof(Cube),nullptr);
        glVertexAttribPointer(1,4,GL_UNSIGNED_BYTE,GL_TRUE,sizeof(Cube),(void*)16);
        glVertexAttribPointer(2,1,GL_FLOAT,GL_FALSE,sizeof(Cube),(void*)20);
        glVertexAttribIPointer(3,1,GL_UNSIGNED_INT,sizeof(Cube),(void*)24);
        for(int i=0;i<4;i++){glEnableVertexAttribArray(i);glVertexAttribDivisor(i,1);}
        glDrawArraysInstanced(GL_TRIANGLES,0,index?36:6,count);
    }
    void draw(const World& world,const Camera& cam,int w,int h,float time=0) {
        glViewport(0,0,w,h);
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        glUseProgram(program);
        auto set=[&](const char* key,V v){glUniform3f(glGetUniformLocation(program,key),v.x,v.y,v.z);};
        set("eye",cam.eye);set("forwardDir",cam.forward);set("rightDir",cam.right);set("upDir",cam.up);
        glUniform1f(glGetUniformLocation(program,"fall"),world.support.offset+world.support.dropped);
        glUniform1f(glGetUniformLocation(program,"day"),world.daylight());
        glUniform1f(glGetUniformLocation(program,"grid"),world.scale);
        glUniform1f(glGetUniformLocation(program,"torch"),world.flash?1.f:0.f);
        for(int i=0;i<2;++i) {
            V l=world.lamps[i];
            glUniform4f(glGetUniformLocation(program,i?"lamp1":"lamp0"),l.x,l.y,l.z,i<world.lights?1.f:0.f);
        }
        float f=std::min(w,h)*cam.zoom/.74f;
        glUniform2f(glGetUniformLocation(program,"lens"),f/w,f/h);
        glUniform1i(glGetUniformLocation(program,"sky"),0);
        batch(0,world.surface.data(),world.surface.size(),uploaded!=world.revision);
        uploaded=world.revision;
        Cube debris[256];
        int i=0;
        for(auto& part:world.pieces) {
            debris[i]=part.cube;
            debris[i++].size*=std::min(1.f,part.life*2);
        }
        batch(1,debris,i,true);
        glUniform1i(glGetUniformLocation(program,"sky"),1);
        glUniform1f(glGetUniformLocation(program,"time"),time);
        for(int i=0;i<4;i++) glDisableVertexAttribArray(i);
        glDepthFunc(GL_LEQUAL);
        glDrawArrays(GL_TRIANGLES,0,3);
        glDepthFunc(GL_LESS);
        if(world.tool>=0) {
            bool changed=equipped!=world.tool;
            if(changed) {equipped=world.tool; weapon=toolMesh(equipped);}
            glClear(GL_DEPTH_BUFFER_BIT);
            glUniform1i(glGetUniformLocation(program,"sky"),0);
            set("forwardDir",{1,0,0}); set("rightDir",{0,-1,0}); set("upDir",{0,0,1});
            float t=std::sin(world.swing*3.141593f);
            float a=equipped==1?-.10f:-.22f+.93f*t,b=equipped==1?.13f:.58f;
            float ca=std::cos(a),sa=std::sin(a),cb=std::cos(b),sb=std::sin(b);
            float pose[]={ca*cb,ca*sb,-sa,-sb,cb,0,sa*cb,sa*sb,ca};
            glUniformMatrix3fv(glGetUniformLocation(program,"pose"),1,GL_FALSE,pose);
            float sway=world.bob*.55f;
            set("grip",{1.14f+.16f*t,(-1.09f+.43f*t)*std::min(1.f,w/(2.f*h)),(equipped==1?-.39f:-.21f)-sway-.05f*t});
            batch(2,weapon.data(),weapon.size(),changed);
        }
        if(glGetError()!=GL_NO_ERROR) throw std::runtime_error("OpenGL ES draw failed");
    }
};
}
