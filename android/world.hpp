// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "ray.hpp"
#include <vector>
#include <stdexcept>
namespace view3d {
struct Cube { V center; float size; unsigned color; float shade; unsigned neighbors=0; };
struct Fragment { Cube cube; V velocity; float life; };
struct World {
    V player{};
    std::vector<Cube> surface;
    std::vector<Fragment> pieces;
    unsigned revision=0;
    void spawn(const Volume& v) {
        player={-std::max(5.f,v.depth()*.85f),v.height()*.5f,std::max(1.5f,v.depth()*.24f)};
    }
    static bool solid(const Volume& v,int x,int y,int z) {
        return x>=0 && y>=0 && z>=0 && x<v.width() && y<v.height() && z<v.depth()
            && v.material(x,y,z);
    }
    static bool blocked(const Volume& v,V p,float r) {
        if(p.z<r) return true;
        for(int x=int(floor(p.x-r));x<=int(floor(p.x+r));++x)
        for(int y=int(floor(p.y-r));y<=int(floor(p.y+r));++y)
        for(int z=int(floor(p.z-r));z<=int(floor(p.z+r));++z)
            if(solid(v,x,y,z)) return true;
        return false;
    }
    void rebuild(const Volume& v) {
        surface.clear();
        for(int z=0;z<v.depth();++z) for(int y=0;y<v.height();++y) for(int x=0;x<v.width();++x) {
            int id=v.material(x,y,z);
            if(!id || (solid(v,x+1,y,z)&&solid(v,x-1,y,z)&&solid(v,x,y+1,z)&&
                       solid(v,x,y-1,z)&&solid(v,x,y,z+1)&&solid(v,x,y,z-1))) continue;
            if(surface.size()>=120000) throw std::runtime_error("GPU: over 120000 surface voxels");
            V center{x+.5f,y+.5f,z+.5f};
            unsigned color=v.color(id);
            if(!color) color=0xff808080u | ((id*7919)&0x7f7f7f);
            float shade=1;
            if(v.width()*v.height()*v.depth()<150000 &&
               trace(v,center+V{-.36f,.26f,.501f},{-.54f,.39f,.75f}).id) shade=.77f;
            unsigned mask=0;
            for(int dz=-1;dz<=1;++dz) for(int dy=-1;dy<=1;++dy) for(int dx=-1;dx<=1;++dx)
                if(solid(v,x+dx,y+dy,z+dz)) mask|=1u<<(13+dx+3*dy+9*dz);
            surface.push_back({center,1,color,shade,mask});
        }
        ++revision;
    }
    void shatter(const Volume& v,Hit h) {
        V normal{0,0,0};
        if(h.axis==0) normal.x=h.sign;
        if(h.axis==1) normal.y=h.sign;
        if(h.axis==2) normal.z=h.sign;
        V p{h.cell[0]+.5f,h.cell[1]+.5f,h.cell[2]+.5f};
        for(int k=0;k<8;++k) {
            V dir{k&1?1.f:-1.f,k&2?1.f:-1.f,k&4?1.f:-1.f};
            if(pieces.size()>=256) pieces.erase(pieces.begin());
            pieces.push_back({{p+dir*.21f,.31f,v.color(h.id),1},
                normal*5+dir*2.7f+V{0,0,3},3.f+.1f*k});
        }
    }
    static void move(const Volume& v,V& p,V& velocity,float r,float dt,float bounce) {
        for(int axis=0;axis<3;++axis) {
            V q=p;
            float& speed=axis==0?velocity.x:axis==1?velocity.y:velocity.z;
            (axis==0?q.x:axis==1?q.y:q.z)+=speed*dt;
            if(blocked(v,q,r)) {
                if(axis==2 && speed<0) {velocity.x*=.8f; velocity.y*=.8f;}
                speed*=-bounce;
            } else p=q;
        }
    }
    void advance(const Volume& v,float dt,V motion) {
        dt=std::clamp(dt,0.f,.08f);
        while(dt>0) {
            float t=std::min(dt,1.f/120);
            dt-=t;
            V velocity=motion*11;
            move(v,player,velocity,.35f,t,0);
            for(auto& f:pieces) {
                f.velocity.z-=22*t;
                move(v,f.cube.center,f.velocity,f.cube.size*.5f,t,.36f);
                f.life-=t;
            }
        }
        pieces.erase(std::remove_if(pieces.begin(),pieces.end(),[](auto& f){return f.life<=0;}),pieces.end());
    }
};
}
