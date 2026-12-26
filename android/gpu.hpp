// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "tools.hpp"
#include "post.hpp"
#include <GLES3/gl3.h>
#include <string>

namespace view3d {
struct Gpu {
    GLuint program=0, buffers[3]{};
    Post post;
    GLuint shadows=0,depthTexture=0;
    unsigned uploaded=0,shadowUpdates=0;
    float lastDay=-1;
    unsigned lastPose=0;
    static constexpr int shadowSize=1024;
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
layout(location=4) in uint bodyId;
uniform mat4 bodies[48];
uniform bool sky,depthOnly;
float occupied(vec3 offset){
    int bit=13+int(dot(offset,vec3(1,3,9)));
    return float((mask>>uint(bit))&1u);
}
uniform vec3 eye,forwardDir,rightDir,upDir;
uniform vec2 lens;
uniform float grid;
uniform highp int pass;
uniform float day;
uniform vec4 tuning;
uniform mat3 pose;
uniform vec3 grip;
uniform vec3 sunDir,sceneCenter,lamps[8];
uniform int numLamps;
uniform mat3 lightBasis;
out vec3 shadowCoord;
out vec3 direct;
out vec4 material;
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
    vec3 localNormal=n;
    if(bodyId!=0u && pass==0) {
        mat4 poseBody=bodies[int(bodyId)-1];
        pos=(poseBody*vec4(cube.xyz+local,1.)).xyz-eye;
        n=mat3(poseBody)*n;
    }
    if(depthOnly){
        gl_Position=vec4(lightBasis*(pos+eye-sceneCenter),1.);
        return;
    }
    if(pass==0 && dot(n,pos)>=0.){
        gl_Position=vec4(2.,2.,2.,1.);
        return;
    }
    shadowCoord=.5+.5*(lightBasis*(pos+eye-sceneCenter+n*.19));
    shadowCoord.z-=.00032;
    if(pass==2) {
        pos=grip+pose*((cube.xyz+local)*.031);
    }
    float z=dot(pos,forwardDir);
    gl_Position=vec4(vec2(dot(pos,rightDir),dot(pos,upDir))*lens,z*1.0001-.100005,z);
    vec3 side=vec3(0);
    side[(a+1)%3]=uv.x*2.-1.;
    vec3 other=2.*local-localNormal-side;
    float occ=occupied(localNormal+side)+occupied(localNormal+other)+occupied(localNormal+side+other);
    if(pass==2) n=pose*n;
    vec3 nLight=pass==2?normalize(vec3(-.6,.6,.7)):sunDir;
    float diffuse=max(dot(n,nLight),0.);
    float finish=pass==0?floor(tint.a*255.+.5):1.;
    vec3 albedo=tint.bgr;
    vec3 hemi=mix(vec3(.44,.34,.25),vec3(.59,.71,.88),.5+.5*n.z);
    vec3 ambient=tuning.y*hemi*mix(.31,1.,shade)*mix(vec3(.18,.28,.46),vec3(1),day);
    vec3 localLight=vec3(0);
    if(pass!=2) {
        for(int i=0;i<8;i++) {
            if(i>=numLamps) break;
            vec3 delta=(lamps[i]-pos-eye)/grid;
            float radius=1.+dot(delta,delta)*.18;
            float amount=(max(dot(n,delta),0.)+.24)/(radius*sqrt(radius));
            localLight+=vec3(1.,.51,.18)*amount*(1.9-day);
        }
    }
    float ao=1.-.145*occ;
    color=albedo*(ambient+localLight)*ao;
    direct=albedo*diffuse*ao;
    if(distance(albedo,vec3(1.,.804,.294))<.01 || finish==4.) {
        color=vec3(1.48,1.04,.52);
        if(finish==4.) color*=vec3(.8,.71,.6);
        direct=vec3(0);
        finish=4.;
    }
    material=vec4(n,finish);
    ray=pos;
})");
        auto fs=compile(GL_FRAGMENT_SHADER,R"(#version 300 es
precision highp float;
precision highp sampler2DShadow;
in vec3 color;
in vec3 direct;
in vec3 ray;
in vec4 material;
in vec2 uv;
in vec3 shadowCoord;
uniform bool sky,depthOnly;
uniform vec3 eye,sunDir,forwardDir;
uniform float time,torch,grid,day;
uniform vec4 tuning;
uniform highp int pass;
uniform sampler2DShadow shadowMap;
uniform bool useShadows;
out vec4 frag;

float hash(vec2 p){
    vec3 q=fract(p.xyx*vec3(.1031,.103,.0973));
    q+=dot(q,q.yzx+33.33);
    return fract((q.x+q.y)*q.z);
}
float noise(vec2 p){
    vec2 i=floor(p),f=fract(p);
    f=f*f*(3.-2.*f);
    return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),
               mix(hash(i+vec2(0,1)),hash(i+1.),f.x),f.y);
}
vec3 skyLight(vec3 d,vec3 haze,vec3 sunlight){
    float facing=max(0.,dot(d,sunDir));
    vec3 high=mix(vec3(.028,.052,.118),vec3(.27,.53,.76),day);
    vec3 air=mix(haze,high,smoothstep(-.05,.73,d.z));
    vec2 p=d.xy/(max(d.z,0.)+.09)*1.8+vec2(.008*time,0);
    float v=.58*noise(p)+.28*noise(p*2.7)+.14*noise(p*6.8);
    float cloud=smoothstep(.43,.75,v)*smoothstep(0.,.23,d.z);
    air=mix(air,haze*(1.13-.25*v)+vec3(.02,.04,.08)*day,cloud*.86);
    air+=sunlight*(.15*pow(facing,6.)+.56*pow(facing,65.)+2.3*pow(facing,1700.));
    return air;
}
vec3 coast(vec3 d,vec3 haze,vec3 sunlight){
    if(d.z>=-.0005 || eye.z<0.) return skyLight(d,haze,sunlight);
    float depth=(eye.z/grid+.12)/(-d.z);
    vec2 p=(eye.xy/grid+d.xy*depth);
    float wave=.12*sin(1.3*p.x+.8*time)+.09*sin(2.7*p.y-time)+.05*sin(5.2*p.x+p.y+.5*time);
    vec3 r=reflect(d,normalize(vec3(.19*wave,wave,1)));
    vec3 sea=mix(vec3(.012,.05,.083),vec3(.055,.25,.29),day);
    sea=mix(sea,skyLight(r,haze,sunlight),.18+.75*pow(1.+d.z,4.));
    return mix(sea,haze,smoothstep(35.,160.,depth));
}
float visibility(){
    if(pass==2 || any(lessThan(shadowCoord,vec3(0))) || any(greaterThan(shadowCoord,vec3(1))))return 1.;
    vec2 p=vec2(.64/1024.,.27/1024.);
    return .25*(texture(shadowMap,shadowCoord+vec3(p,0))+
                texture(shadowMap,shadowCoord-vec3(p,0))+
                texture(shadowMap,shadowCoord+vec3(-p.y,p.x,0))+
                texture(shadowMap,shadowCoord+vec3(p.y,-p.x,0)));
}
vec3 grade(vec3 c){
    c=max(vec3(0.),mix(vec3(dot(c,vec3(.2126,.7152,.0722))),c,tuning.w));
    // Soft shoulder above diffuse white.
    vec3 x=max(vec3(0),c-.69);
    return min(c,vec3(.69))+.31*x/(x+.31);
}
void main(){
    if(depthOnly){frag=vec4(0);return;}
    float dusk=day*(1.-day)*4.;
    vec3 haze=mix(vec3(.092,.15,.235),vec3(.99,.88,.71),day)+vec3(.42,.075,-.01)*dusk;
    vec3 sunlight=vec3(1.13,.91,.65)*day+vec3(.53,.06,-.12)*dusk;
    sunlight*=tuning.x;
    vec3 d=normalize(ray);
    if(sky){frag=vec4(grade(coast(d,haze,sunlight)),1.);return;}
    float sun=useShadows?visibility():1.;
    vec3 n=material.xyz;
    vec3 pos=(ray+eye)/grid;
    vec3 r=reflect(d,n);
    float edge=min(min(uv.x,uv.y),min(1.-uv.x,1.-uv.y));
    vec3 lit=color+direct*sun*sunlight;
    float glint=max(dot(r,sunDir),0.);
    float fresnel=pow(1.-clamp(-dot(d,n),0.,1.),4.);
    float f=material.w;
    if(f<3.5) {
        float grain=hash(floor((pos.xy+pos.zz*vec2(.74,1.73))*16.));
        lit*=(.957+.075*grain)*(.965+.035*smoothstep(0.,.035,edge));
        if(f>.5 && pass!=2){
            float wet=step(1.5,f);
            float spec=mix(.14,.55,wet);
            vec3 env=mix(haze,vec3(.23,.42,.68)*day,clamp(r.z,0.,1.));
            lit=mix(lit,env*(.35+.65*sun),spec*(.24+.76*fresnel));
            lit+=sunlight*sun*spec*pow(glint,mix(32.,104.,wet));
        }
    }
    float dist=length(ray)/grid;
    float cone=pass==2?0.:smoothstep(.88,.986,dot(d,forwardDir));
    lit+=torch*cone*(color+direct*.6+vec3(.15))*vec3(1.,.94,.76)/(1.+.008*dist*dist);
    float fog=pass==2?0.:1.-exp(-max(0.,dist-4.)*tuning.z*(.0065+.009*dusk));
    haze+=sunlight*.37*pow(max(dot(d,sunDir),0.),6.);
    frag=vec4(grade(mix(lit,haze,fog)),f==2. && n.z>.9?.18:1.);
})");
        glAttachShader(program,vs); glAttachShader(program,fs);
        glLinkProgram(program);
        glDeleteShader(vs); glDeleteShader(fs);
        GLint ok;
        glGetProgramiv(program,GL_LINK_STATUS,&ok);
        if(!ok) {char msg[512]{}; glGetProgramInfoLog(program,sizeof msg,nullptr,msg); throw std::runtime_error(msg);}
        post.init(compile);
        glGenBuffers(3,buffers);
        glGenTextures(1,&depthTexture);
        glBindTexture(GL_TEXTURE_2D,depthTexture);
        glTexStorage2D(GL_TEXTURE_2D,1,GL_DEPTH_COMPONENT24,shadowSize,shadowSize);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_COMPARE_MODE,GL_COMPARE_REF_TO_TEXTURE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_COMPARE_FUNC,GL_LEQUAL);
        glGenFramebuffers(1,&shadows);
        glBindFramebuffer(GL_FRAMEBUFFER,shadows);
        glFramebufferTexture2D(GL_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_TEXTURE_2D,depthTexture,0);
        GLenum none=GL_NONE;
        glDrawBuffers(1,&none);
        glReadBuffer(GL_NONE);
        if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)
            throw std::runtime_error("Shadow framebuffer incomplete");
        glBindFramebuffer(GL_FRAMEBUFFER,0);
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
        glVertexAttribIPointer(4,1,GL_UNSIGNED_INT,sizeof(Cube),(void*)28);
        for(int i=0;i<5;i++){glEnableVertexAttribArray(i);glVertexAttribDivisor(i,1);}
        glDrawArraysInstanced(GL_TRIANGLES,0,index?36:6,count);
    }
    void draw(const World& world,const Camera& cam,int w,int h,float time=0) {
        const int width=w,height=h;
        if(world.enhanced) {
            post.begin(w,h);
        }
        glViewport(0,0,w,h);
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        glUseProgram(program);
        auto set=[&](const char* key,V v){glUniform3f(glGetUniformLocation(program,key),v.x,v.y,v.z);};
        set("eye",cam.eye);set("forwardDir",cam.forward);set("rightDir",cam.right);set("upDir",cam.up);
        static_assert(Support::maxBodies==48);
        float poses[Support::maxBodies*16];
        int count=0;
        for(size_t i=1;i<world.support.bodies.size();i++){
            const Rigid& b=world.support.bodies[i];
            for(V axis:{b.axes.x,b.axes.y,b.axes.z,b.point({})}){
                poses[count++]=axis.x; poses[count++]=axis.y; poses[count++]=axis.z; poses[count++]=0;
            }
            poses[count-1]=1;
        }
        if(count) glUniformMatrix4fv(glGetUniformLocation(program,"bodies[0]"),count/16,GL_FALSE,poses);
        glUniform4f(glGetUniformLocation(program,"tuning"),world.sun*world.userSun,world.ambient,world.fog*world.userFog,world.saturation);
        glUniform1f(glGetUniformLocation(program,"day"),world.daylight());
        glUniform1f(glGetUniformLocation(program,"grid"),world.scale);
        glUniform1f(glGetUniformLocation(program,"torch"),world.flash?1.f:0.f);
        glUniform1i(glGetUniformLocation(program,"numLamps"),world.lights);
        for(int i=0;i<world.lights;i++) {
            V lamp=world.lamps[i];
            lamp=world.support.bodies[world.lampBody[i]].point(lamp);
            set(("lamps["+std::to_string(i)+"]").c_str(),lamp);
        }
        // Orthographic shadow volume fixed in world coordinates, independent of the camera.
        float day=std::round(world.daylight()*100)/100;
        float angle=-.5f-(day-.46f)*2.7f,el=.05f+.79f*day*day;
        float ca=std::cos(angle),sa=std::sin(angle),ce=std::cos(el),se=std::sin(el);
        V sun{ce*ca,ce*sa,se},half=world.bounds*.5f;
        set("sunDir",sun);
        set("sceneCenter",half);
        float radius=std::sqrt(half.x*half.x+half.y*half.y+half.z*half.z)+1;
        float basis[]={-sa,-se*ca,-sun.x, ca,-se*sa,-sun.y, 0,ce,-sun.z};
        for(auto& n:basis) n/=radius;
        glUniformMatrix3fv(glGetUniformLocation(program,"lightBasis"),1,GL_FALSE,basis);

        glUniform1i(glGetUniformLocation(program,"sky"),0);
        glUniform1i(glGetUniformLocation(program,"useShadows"),world.shadows);
        if(!world.shadows)lastDay=-1;
        if(world.shadows && (lastDay!=day || lastPose!=world.support.revision || uploaded!=world.revision)) {
            glBindFramebuffer(GL_FRAMEBUFFER,shadows);
            glViewport(0,0,shadowSize,shadowSize);
            glClear(GL_DEPTH_BUFFER_BIT);
            glBindTexture(GL_TEXTURE_2D,0);
            glUniform1i(glGetUniformLocation(program,"depthOnly"),1);
            batch(0,world.surface.data(),world.surface.size(),uploaded!=world.revision);
            glUniform1i(glGetUniformLocation(program,"depthOnly"),0);
            glBindFramebuffer(GL_FRAMEBUFFER,world.enhanced?post.frame:0);
            glViewport(0,0,w,h);
            lastDay=day; lastPose=world.support.revision; uploaded=world.revision;
            ++shadowUpdates;
        }
        glBindTexture(GL_TEXTURE_2D,depthTexture);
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
        for(int i=0;i<5;i++) glDisableVertexAttribArray(i);
        glDepthFunc(GL_LEQUAL);
        glDrawArrays(GL_TRIANGLES,0,3);
        glDepthFunc(GL_LESS);
        if(world.enhanced) {
            post.resolve(width,height,cam,world.scale);
            glUseProgram(program);
            glBindTexture(GL_TEXTURE_2D,depthTexture);
        }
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
