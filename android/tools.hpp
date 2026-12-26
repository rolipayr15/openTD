// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "world.hpp"
namespace view3d {
// Local coordinates: X along the barrel, Z towards the top of the tool.
inline std::vector<Cube> toolMesh(int tool) {
    std::vector<Cube> mesh;
    auto box=[&](int x,int y,int z,int w,int h,int d,unsigned rgb) {
        for(int i=x;i<x+w;i++) for(int j=y;j<y+h;j++) for(int k=z;k<z+d;k++) {
            if(i>x && i<x+w-1 && j>y && j<y+h-1 && k>z && k<z+d-1) continue;
            mesh.push_back({{i+.5f,j+.5f,k+.5f},1,0xff000000u|rgb,1});
        }
    };
    constexpr unsigned rubber=0x1e2b38,steel=0x8097aa,edge=0xc5d5da,iron=0x435769,amber=0xf08a23;
    if(tool==1) {
        box(-6,-2,-15,5,4,12,rubber);
        box(-7,-3,-16,8,6,3,iron);
        box(-6,-2,-3,10,4,6,amber);
        box(-6,-3,-2,10,1,4,amber);
        box(-6,2,-2,10,1,4,amber);
        for(int i=-5;i<-1;i+=2) box(i,3,-1,1,1,3,rubber);
        box(-8,-2,-2,2,4,4,iron);
        box(-9,-1,0,1,2,1,0x56eec6);
        box(4,-3,-3,2,6,6,rubber);
        box(6,-2,-2,3,4,4,steel);
        for(int i=9;i<19;i++) box(i,-1,-1,1,2,2,i%2?edge:iron);
        box(2,3,0,2,1,1,0xffcd4b);
    } else {
        box(-1,-1,-27,2,2,21,0xa76b40);
        for(int k=-26;k<-11;k+=3) box(-2,-2,k,4,4,2,rubber);
        box(-2,-2,-6,4,4,3,amber);
        if(tool==2) {
            box(-7,-3,-3,14,6,6,iron);
            for(int i:{-9,7}) box(i,-3,-3,2,6,6,steel);
            box(-2,-3,3,4,6,1,amber);
            box(-6,-2,3,4,4,1,steel);
        } else {
            box(-3,-2,-3,6,4,5,iron);
            for(int i=0;i<5;i++) {
                box(3+i*2,-1,-1-i,2,2,i<3?3:2,i==4?edge:steel);
                box(-4-i,-2,-1-i/2,1,4,3,i==4?edge:steel);
            }
        }
    }
    return mesh;
}
}
