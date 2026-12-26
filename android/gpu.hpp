// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "world.hpp"
#include <GLES3/gl3.h>
#include <string>

namespace view3d {
struct Gpu {
    GLuint program=0, buffers[2]{};
    unsigned uploaded=0;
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
        uploaded=0;
        program=glCreateProgram();
        auto vs=compile(GL_VERTEX_SHADER,R"(#version 300 es
layout(location=0) in vec4 cube;
layout(location=1) in vec4 tint;
layout(location=2) in float shade;
uniform vec3 eye,forwardDir,rightDir,upDir;
uniform vec2 lens;
out vec3 color;
out vec2 uv;
const vec2 corners[6]=vec2[6](vec2(0,0),vec2(1,0),vec2(1,1),vec2(0,0),vec2(1,1),vec2(0,1));
void main(){
    int face=gl_VertexID/6;
    int a=face/2;
    vec3 n=vec3(0);
    n[a]=(face%2==0)?1.0:-1.0;
    uv=corners[gl_VertexID%6];
    if(face%2==1) uv.x=1.-uv.x;
    vec3 local=n*.5;
    local[(a+1)%3]=uv.x-.5;
    local[(a+2)%3]=uv.y-.5;
    vec3 pos=cube.xyz+local*cube.w-eye;
    float z=dot(pos,forwardDir);
    gl_Position=vec4(vec2(dot(pos,rightDir),dot(pos,upDir))*lens,z*1.0001-.100005,z);
    float light=.62+.13*n.z+.46*max(dot(n,vec3(-.54,.39,.75)),0.);
    color=tint.bgr*(vec3(light)+vec3(0,.01,.065))*shade;
})");
        auto fs=compile(GL_FRAGMENT_SHADER,R"(#version 300 es
precision highp float;
in vec3 color;
in vec2 uv;
out vec4 frag;
void main(){
    vec2 edge=min(uv,1.-uv);
    frag=vec4(color*(.84+.16*smoothstep(0.,.04,min(edge.x,edge.y))),1.);
})");
        glAttachShader(program,vs); glAttachShader(program,fs);
        glLinkProgram(program);
        glDeleteShader(vs); glDeleteShader(fs);
        GLint ok;
        glGetProgramiv(program,GL_LINK_STATUS,&ok);
        if(!ok) throw std::runtime_error("GL link failed");
        glGenBuffers(2,buffers);
        glEnable(GL_DEPTH_TEST);
        glEnable(GL_CULL_FACE);
        glClearColor(.073f,.17f,.235f,1);
    }
    void batch(int index,const Cube* data,int count,bool changed) {
        if(!count) return;
        glBindBuffer(GL_ARRAY_BUFFER,buffers[index]);
        if(changed) glBufferData(GL_ARRAY_BUFFER,count*sizeof(Cube),data,index?GL_STREAM_DRAW:GL_STATIC_DRAW);
        glVertexAttribPointer(0,4,GL_FLOAT,GL_FALSE,sizeof(Cube),nullptr);
        glVertexAttribPointer(1,4,GL_UNSIGNED_BYTE,GL_TRUE,sizeof(Cube),(void*)16);
        glVertexAttribPointer(2,1,GL_FLOAT,GL_FALSE,sizeof(Cube),(void*)20);
        for(int i=0;i<3;i++){glEnableVertexAttribArray(i);glVertexAttribDivisor(i,1);}
        glDrawArraysInstanced(GL_TRIANGLES,0,36,count);
    }
    void draw(const World& world,const Camera& cam,int w,int h) {
        glViewport(0,0,w,h);
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        glUseProgram(program);
        auto set=[&](const char* key,V v){glUniform3f(glGetUniformLocation(program,key),v.x,v.y,v.z);};
        set("eye",cam.eye);set("forwardDir",cam.forward);set("rightDir",cam.right);set("upDir",cam.up);
        float f=std::min(w,h)*cam.zoom/.74f;
        glUniform2f(glGetUniformLocation(program,"lens"),f/w,f/h);
        batch(0,world.surface.data(),world.surface.size(),uploaded!=world.revision);
        uploaded=world.revision;
        Cube debris[256];
        int i=0;
        for(auto& part:world.pieces) {
            debris[i]=part.cube;
            debris[i++].size*=std::min(1.f,part.life*2);
        }
        batch(1,debris,i,true);
        if(glGetError()!=GL_NO_ERROR) throw std::runtime_error("OpenGL ES draw failed");
    }
};
}
