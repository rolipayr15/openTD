// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "../volume.hpp"
#include <algorithm>
#include <cmath>

namespace view3d {
using opentd::Volume;
struct V {
    float x,y,z;
    float operator[](int a) const { return a==0?x:a==1?y:z; }
    V operator-(V b) const {return {x-b.x,y-b.y,z-b.z};}
    V operator+(V b) const {return {x+b.x,y+b.y,z+b.z};}
    V operator*(float s) const {return {x*s,y*s,z*s};}
};
struct Hit {
    int cell[3]{}, axis=0, sign=1, id=0;
    float t=0;
};

// Clip against the model, then advance between grid planes in ray order.
inline Hit trace(const Volume& v,V o,V d,const unsigned char* owners=nullptr,int owner=0) {
    const int size[]={v.width(),v.height(),v.depth()};
    float end=1e20f, next[3],delta[3];
    int step[3];
    Hit h;
    for(int a=0;a<3;++a) {
        step[a]=d[a]<0?-1:1;
        if(std::abs(d[a])<1e-8f) {
            if(o[a]<0 || o[a]>=size[a]) return {};
            delta[a]=1e20f;
            continue;
        }
        float inv=1/d[a], lo=-o[a]*inv, hi=(size[a]-o[a])*inv;
        if(lo>hi) std::swap(lo,hi);
        if(lo>h.t) {h.t=lo; h.axis=a;}
        end=std::min(end,hi);
        delta[a]=std::abs(inv);
    }
    if(h.t>=end) return {};
    for(int a=0;a<3;++a) {
        h.cell[a]=std::clamp(int(o[a]+d[a]*(h.t+.0001f)),0,size[a]-1);
        int plane=h.cell[a]+(step[a]>0);
        next[a]=delta[a]==1e20f?1e20f:(plane-o[a])/d[a];
    }
    while(true) {
        h.id=v.material(h.cell[0],h.cell[1],h.cell[2]);
        if(owners && owners[(h.cell[2]*v.height()+h.cell[1])*v.width()+h.cell[0]]!=owner) h.id=0;
        if(h.id) { h.sign=-step[h.axis]; return h; }
        h.t=std::min({next[0],next[1],next[2]});
        if(h.t>=end) return {};
        for(int a=0;a<3;++a) if(next[a]<=h.t) {
            h.axis=a;
            h.cell[a]+=step[a];
            if(h.cell[a]<0 || h.cell[a]>=size[a]) return {};
            next[a]+=delta[a];
        }
    }
}

struct Camera {
    V eye,forward,right,up;
    float zoom;
    Camera(const Volume& v,float yaw,float pitch,float scale):zoom(scale) {
        float c=std::cos(yaw),s=std::sin(yaw),p=std::sin(pitch),q=std::cos(pitch);
        forward={q*c,q*s,-p};
        right={s,-c,0};
        up={p*c,p*s,q};
        V center={v.width()*.5f,v.height()*.5f,v.depth()*.5f};
        eye=center+forward*(-1.92f*std::max({v.width(),v.height(),v.depth()}));
    }
    V ray(float x,float y) const { return forward+(right*x+up*y)*(.74f/zoom); }
};
inline int rgb(float r,float g,float b) {
    auto byte=[](float c){return int(std::clamp(c,0.f,255.f));};
    return 0xff000000u | (byte(r)<<16) | (byte(g)<<8) | byte(b);
}
inline int pixel(const Volume& v,V o,V d,bool quality) {
    Hit h=trace(v,o,d);
    if(!h.id) {
        float t=std::clamp(.65f+d.z,0.f,1.f);
        return rgb(13+33*t,33+56*t,52+60*t);
    }
    V p=o+d*h.t;
    constexpr V sun={-.54f,.39f,.75f};
    float direct=std::max(0.f,sun[h.axis]*h.sign);
    if(quality && direct>0 && trace(v,p+sun*.002f,sun).id) direct=0;
    float light=(h.axis==2?(h.sign>0?.76f:.43f):h.axis==0?.64f:.57f)+direct*.48f;
    float edge=1;
    for(int a=0;a<3;++a) if(a!=h.axis) {
        float u=p[a]-h.cell[a];
        edge=std::min({edge,u,1-u});
    }
    light*=.86f+.14f*std::clamp(edge*21,0.f,1.f);
    unsigned color=v.color(h.id);
    if(!color) color=0x808080 | ((h.id*7919)&0x7f7f7f);
    if(color==0xffffcd4b) light=1.14f;
    return rgb(((color>>16)&255)*light,((color>>8)&255)*light,(color&255)*(light+.07f));
}
inline void draw(const Volume& v,const Camera& cam,int w,int h,bool quality,int* pixels) {
    float div=1.f/std::min(w,h);
    for(int y=0;y<h;++y) for(int x=0;x<w;++x)
        *pixels++=pixel(v,cam.eye,cam.ray((2*x+1-w)*div,(h-2*y-1)*div),quality);
}
}
