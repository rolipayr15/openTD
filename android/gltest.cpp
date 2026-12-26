// SPDX-License-Identifier: GPL-3.0-only
#include "gpu.hpp"
#include "editor.hpp"
#include <EGL/egl.h>
#include <cassert>
#include <fstream>
#include <iostream>
using namespace view3d;
int main(int argc,char** argv) {
    auto display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    assert(eglInitialize(display,nullptr,nullptr));
    EGLConfig cfg;
    EGLint count;
    EGLint attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,
        EGL_DEPTH_SIZE,16,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_NONE};
    assert(eglChooseConfig(display,attrs,&cfg,1,&count)&&count);
    EGLint context[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    EGLint size[]={EGL_WIDTH,800,EGL_HEIGHT,360,EGL_NONE};
    auto surface=eglCreatePbufferSurface(display,cfg,size);
    auto ctx=eglCreateContext(display,cfg,EGL_NO_CONTEXT,context);
    assert(eglMakeCurrent(display,surface,surface,ctx));
    std::cerr<<glGetString(GL_RENDERER)<<std::endl;
    Gpu gpu;
    gpu.init();
    std::ifstream s("bridge.vox",std::ios::binary);
    auto v=Volume::load(opentd::Bytes(std::istreambuf_iterator<char>(s),{}));
    Camera c(v,0,-.12,1.24);
    World w;
    for(int id:{6,10,11,13,19,26,29}) w.finish[id]=1;
    w.finish[38]=2;w.finish[27]=3;w.finish[28]=4;
    w.support.strength[12]=4;
    for(int id:{16,30,31,32})w.support.strength[id]=1.8f;
    w.support.bearing=41; w.support.scan(v,w.finish);
    w.playerSize=1.5f; w.customStart=true; w.startPoint={10,78,4}; w.scale=4; w.tool=1; w.spawn(v); c.eye=w.player*w.scale;w.rebuild(v);
    gpu.draw(w,c,800,360);
    unsigned char pixels[360][800][4];
    glReadPixels(0,0,800,360,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
    assert(pixels[180][400][0]!=pixels[0][0][0]);
    std::cout<<"P6\n800 360\n255\n";
    for(int y=359;y>=0;y--)for(auto& p:pixels[y]) std::cout.write((char*)p,3);
    assert(gpu.shadowUpdates==1);
    gpu.draw(w,c,800,360);
    assert(gpu.shadowUpdates==1);
    w.enhanced=false; gpu.draw(w,c,800,360);
    w.enhanced=true;
    w.sky=2;
    gpu.draw(w,c,800,360);
    assert(gpu.shadowUpdates==2);
    unsigned char night[4];
    glReadPixels(0,0,1,1,GL_RGBA,GL_UNSIGNED_BYTE,night);
    assert(night[0]<pixels[0][0][0]);
    w.sky=3; w.skyTime=60;
    assert(w.daylight()<.01f);
    w.flash=true;
    for(int i:{0,1,2}) {w.tool=i;w.swing=.5;gpu.draw(w,c,800,360);}
    w.tool=-1;
    w.flash=false;w.sky=0;
    auto snapshot=[&](int frame){
        gpu.draw(w,c,800,360);
        if(argc<2)return;
        glReadPixels(0,0,800,360,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        std::ofstream out(std::string(argv[1])+std::to_string(frame)+".ppm",std::ios::binary);
        out<<"P6\n800 360\n255\n";
        for(int y=359;y>=0;y--)for(auto& p:pixels[y])out.write((char*)p,3);
    };
    auto cut=[&](int y){
        for(int i=0;i<4;i++)for(int j=0;j<4;j++)for(int z=11;z<=22;z++)
            v.erase(80+i,y+j,z);
        w.support.scan(v,w.finish,V{80,y+2.f,16},{1,0,0},2800);
        w.rebuild(v);
    };
    snapshot(0);
    cut(40);
    for(int i=0;i<48;i++){
        w.advance(v,1.f/60,{});
        if(i==32)snapshot(4);
    }
    snapshot(1);
    auto updates=gpu.shadowUpdates;
    w.advance(v,.016,{});
    snapshot(2);
    assert(gpu.shadowUpdates>updates);
    cut(112);
    for(int i=0;i<90;i++)w.advance(v,1.f/60,{});
    snapshot(3);
    assert(w.support.broken>0 && !w.pieces.empty() && w.pieces.size()<=256);
    // Isolate the subsequent hand-tool test from collision debris.
    w.pieces.clear();
    c=Camera(v,-.65,.35,1.87);
    Hit hit=trace(v,c.eye,c.forward);
    assert(hit.id && v.erase(hit.cell[0],hit.cell[1],hit.cell[2]));
    w.shatter(v,hit);w.rebuild(v);
    for(int i=0;i<30;i++) {
        w.advance(v,.016,{1,0,0});
        gpu.draw(w,c,800,360);
    }
    assert(w.pieces.size()==8);
    c.eye=w.player*w.scale;
    gpu.draw(w,c,800,360);
    glFinish();
    auto prev=gpu.shadowUpdates;
    w.shadows=false;w.enhanced=false;
    gpu.draw(w,c,480,216);
    assert(gpu.shadowUpdates==prev);
    w.shadows=true;w.enhanced=true;
    gpu.draw(w,c,800,360);
    assert(gpu.shadowUpdates==prev+1);
    Draft draft(v,w);
    auto view=draft.view(-.55f,.57f,2,0,0);
    gpu.uploaded=0;
    gpu.draw(draft.preview,view,800,360);
    if(argc>1){
        glReadPixels(0,0,800,360,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        std::ofstream out(std::string(argv[1])+"draft.ppm",std::ios::binary);
        out<<"P6\n800 360\n255\n";
        for(int y=359;y>=0;y--)for(auto& p:pixels[y])out.write((char*)p,3);
    }
    assert(draft.brush(view,0,0,1,3,2)>0);
    gpu.draw(draft.preview,view,800,360);
    assert(glGetError()==GL_NO_ERROR);
}
