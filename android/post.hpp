// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <GLES3/gl3.h>
#include "ray.hpp"
namespace view3d {
// Scene alpha is a surface class, never transparency. Only pavement on the
// upper face needs a screen-space reflection ray. Tools draw after resolve.
struct Post {
    GLuint program=0,frame=0,color=0,depth=0;
    int w=0,h=0;
    template<class Compiler> void init(Compiler compile) {
        const auto vs=compile(GL_VERTEX_SHADER,R"(#version 300 es
out vec2 uv;
void main(){
    uv=gl_VertexID==0?vec2(0,0):gl_VertexID==1?vec2(2,0):vec2(0,2);
    gl_Position=vec4(uv*2.-1.,0.,1.);
})");
        const auto fs=compile(GL_FRAGMENT_SHADER,R"(#version 300 es
precision highp float;
uniform highp sampler2D scene,depth;
uniform vec3 up;
uniform vec2 lens;
uniform float grid;
in vec2 uv;
out vec4 frag;
float distanceAt(vec2 t){
    return .0500025/(1.00005-textureLod(depth,t,0.).x);
}
vec3 reflection(vec3 base){
    vec3 ray=vec3((uv*2.-1.)/lens,1.);
    vec3 origin=ray*distanceAt(uv);
    vec3 r=reflect(normalize(ray),up);
    float travel=.52*grid;
    for(int i=0;i<16;i++){
        vec3 p=origin+travel*r;
        vec2 t=.5+.5*lens*p.xy/p.z;
        if(p.z<=.1 || any(lessThan(t,vec2(.002))) || any(greaterThan(t,vec2(.998))))break;
        float delta=p.z-distanceAt(t);
        if(delta>0. && delta<.6*grid+.4*travel){
            float fade=smoothstep(.0,.13,min(min(t.x,t.y),min(1.-t.x,1.-t.y)));
            vec3 c=textureLod(scene,t,1.35).rgb;
            float amount=pow(1.-clamp(dot(up,r),0.,1.),3.);
            return mix(base*.82,c,fade*(.2+.49*amount));
        }
        travel*=1.34;
    }
    return base;
}
vec3 bright(vec2 p,float level){
    vec3 c=textureLod(scene,p,level).rgb;
    return c*smoothstep(.56,.94,max(c.r,max(c.g,c.b)));
}
void main(){
    vec4 raw=textureLod(scene,uv,0.);
    vec3 c=raw.rgb;
    if(raw.a<.45)c=reflection(c);
    // Gather bright regions across two spatial scales for a soft light halo.
    vec2 spread=vec2(12.)/vec2(textureSize(scene,0));
    vec3 glow=bright(uv,2.4)*.16+bright(uv,4.7)*.11;
    glow+=.062*(bright(uv+spread,3.8)+bright(uv-spread,3.8)+
                 bright(uv+vec2(spread.x,-spread.y),3.8)+bright(uv+vec2(-spread.x,spread.y),3.8));
    c+=glow*(1.-c*.82);
    vec2 corner=uv*2.-1.;
    c=(c-.4)*1.07+.4;
    c*=1.-.085*dot(corner,corner);
    frag=vec4(c,1);
})");
        program=glCreateProgram();
        glAttachShader(program,vs);glAttachShader(program,fs);
        glLinkProgram(program);
        glDeleteShader(vs);glDeleteShader(fs);
        GLint ok;
        glGetProgramiv(program,GL_LINK_STATUS,&ok);
        if(!ok) throw std::runtime_error("Post link failed");
        glGenFramebuffers(1,&frame);
        glGenTextures(1,&color); glGenTextures(1,&depth);
        w=h=0;
    }
    void begin(int width,int height) {
        glBindFramebuffer(GL_FRAMEBUFFER,frame);
        if(width==w && height==h) return;
        w=width;h=height;
        auto create=[&](GLuint id,GLenum format,GLenum type,GLenum attachment,GLenum storage){
            glBindTexture(GL_TEXTURE_2D,id);
            glTexImage2D(GL_TEXTURE_2D,0,storage,w,h,0,format,type,nullptr);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,id==depth?GL_NEAREST:GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,id==depth?GL_NEAREST:GL_LINEAR_MIPMAP_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            glFramebufferTexture2D(GL_FRAMEBUFFER,attachment,GL_TEXTURE_2D,id,0);
        };
        create(color,GL_RGBA,GL_UNSIGNED_BYTE,GL_COLOR_ATTACHMENT0,GL_RGBA8);
        create(depth,GL_DEPTH_COMPONENT,GL_UNSIGNED_INT,GL_DEPTH_ATTACHMENT,GL_DEPTH_COMPONENT24);
        if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)
            throw std::runtime_error("Scene framebuffer incomplete");
    }
    void resolve(int width,int height,const Camera& cam,float grid) {
        glBindFramebuffer(GL_FRAMEBUFFER,0);
        glViewport(0,0,width,height);
        glUseProgram(program);
        glActiveTexture(GL_TEXTURE1);glBindTexture(GL_TEXTURE_2D,depth);
        glUniform1i(glGetUniformLocation(program,"depth"),1);
        glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,color);
        glGenerateMipmap(GL_TEXTURE_2D);
        glUniform1i(glGetUniformLocation(program,"scene"),0);
        float f=std::min(w,h)*cam.zoom/.74f;
        glUniform2f(glGetUniformLocation(program,"lens"),f/w,f/h);
        glUniform3f(glGetUniformLocation(program,"up"),cam.right.z,cam.up.z,cam.forward.z);
        glUniform1f(glGetUniformLocation(program,"grid"),grid);
        glDisable(GL_DEPTH_TEST);
        glDrawArrays(GL_TRIANGLES,0,3);
        glEnable(GL_DEPTH_TEST);
    }
};
}
