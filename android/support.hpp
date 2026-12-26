// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "ray.hpp"
#include <stdexcept>
namespace view3d {
// Cells connected through faces carry load. Detached groups keep their shape
// and can land on the floor or on another group, without welding to side walls.
struct Support {
    std::vector<unsigned char> moving;
    std::vector<int> falling;
    float speed=0,offset=0;
    int dropped=0;
    int landed=0;
    void scan(const Volume& v,bool edit) {
        int w=v.width(),h=v.height(),plane=w*h,n=plane*v.depth();
        if(edit) {
            moving.assign(n,0);
            falling.clear();
            for(int i=0;i<n;++i) {
                if(!v.material(i%w,(i/w)%h,i/plane)) continue;
                moving[i]=1;
                falling.push_back(i);
            }
        }
        std::vector<int> roots;
        auto support=[&](int i){
            if(moving[i]) {moving[i]=0;roots.push_back(i);}
        };
        for(int i:falling) {
            if(i<plane || (!moving[i-plane] && v.material(i%w,(i/w)%h,i/plane-1))) support(i);
        }
        for(size_t k=0;k<roots.size();++k) {
            int i=roots[k],x=i%w,y=(i/w)%h;
            if(x) support(i-1);
            if(x+1<w) support(i+1);
            if(y) support(i-w);
            if(y+1<h) support(i+w);
            if(i>=plane) support(i-plane);
            if(i+plane<n) support(i+plane);
        }
        if(!edit) landed+=int(roots.size());
        falling.erase(std::remove_if(falling.begin(),falling.end(),
            [&](int i){return !moving[i];}),falling.end());
        if(falling.empty()) speed=offset=0;
    }
    bool advance(Volume& v,float dt,float scale) {
        if(falling.empty()) return false;
        int w=v.width(),h=v.height(),plane=w*h;
        offset+=speed*dt+16*scale*dt*dt;
        speed+=32*scale*dt;
        bool changed=false;
        while(offset>=1 && !falling.empty()) {
            offset-=1;
            // Sorted bottom first so each destination is unoccupied.
            for(int& i:falling) {
                int x=i%w,y=(i/w)%h,z=i/plane;
                if(!v.place(x,y,z-1,v.material(x,y,z))) throw std::logic_error("Blocked fall");
                v.erase(x,y,z);
                moving[i]=0;
                i-=plane;
                moving[i]=1;
            }
            ++dropped;
            auto count=falling.size();
            scan(v,false);
            if(falling.size()!=count) changed=true;
        }
        return changed;
    }
};
}
