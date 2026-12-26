// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "world.hpp"
#include <deque>
namespace view3d {
// A static, independently editable snapshot. Never change the live simulation.
struct Draft {
    Volume grid;
    World preview;
    struct Change {int x,y,z,before,after;};
    using Stroke=std::vector<Change>;
    std::deque<Stroke> undo,redo;
    Draft(const Volume& original,const World& live):grid(original){
        preview.scale=live.scale;
        std::copy_n(live.finish,256,preview.finish);
        preview.sky=live.sky;preview.skyTime=live.skyTime;
        preview.sun=live.sun;preview.ambient=live.ambient;preview.fog=live.fog;
        preview.userSun=live.userSun;preview.userFog=live.userFog;preview.saturation=live.saturation;
        // Bake detached parts back onto the voxel lattice, with static cells taking priority.
        if(live.support.bodies.size()>1){
            int w=grid.width(),plane=w*grid.height(),n=int(grid.dense().size());
            for(int i=0;i<n;++i)if(original.dense()[i] && live.support.owner(i))
                grid.erase(i%w,i/w%grid.height(),i/plane);
            for(int i=0;i<n;++i)if(original.dense()[i] && live.support.owner(i)){
                auto q=live.support.bodies[live.support.owner(i)].point({i%w+.5f,i/w%grid.height()+.5f,i/plane+.5f});
                int x=int(floor(q.x)),y=int(floor(q.y)),z=int(floor(q.z));
                if(inside(x,y,z))grid.place(x,y,z,original.dense()[i]);
            }
        }
        preview.rebuild(grid);
    }
    bool inside(int x,int y,int z)const{
        return x>=0 && y>=0 && z>=0 && x<grid.width() && y<grid.height() && z<grid.depth();
    }
    Camera view(float yaw,float pitch,float zoom,float panX,float panY)const{
        Camera c(grid,yaw,pitch,zoom);
        c.eye=c.eye+c.right*panX+c.up*panY;
        return c;
    }
    void apply(const Stroke& s,bool forward){
        auto write=[&](bool next){
            for(auto& c:s){
                grid.erase(c.x,c.y,c.z);
                grid.place(c.x,c.y,c.z,next?c.after:c.before);
            }
        };
        write(forward);
        try{preview.rebuild(grid);}
        catch(...){write(!forward);preview.rebuild(grid);throw;}
    }
    int history(bool again){
        auto& src=again?redo:undo;
        auto& dst=again?undo:redo;
        if(src.empty())return 0;
        apply(src.back(),again);
        dst.push_back(std::move(src.back()));src.pop_back();return 1;
    }
    // Brush diameter is odd. Its base lies on the selected face.
    int brush(const Camera& c,float u,float v,int mode,int id,int radius){
        if(mode<0 || mode>3 || id<1 || id>255 || radius<0 || radius>4)return 0;
        auto d=c.ray(u,v);
        auto h=trace(grid,c.eye,d);
        if(mode==3)return h.id;
        if(!h.id){
            if(mode!=0 || std::abs(d.z)<.00001f)return 0;
            float t=-c.eye.z/d.z;
            if(t<0)return 0;
            V p=c.eye+d*t;
            h.cell[0]=int(floor(p.x));h.cell[1]=int(floor(p.y));h.cell[2]=-1;
            h.axis=2;h.sign=1;
        }
        Stroke s;
        for(int i=-radius;i<=radius;i++)for(int j=-radius;j<=radius;j++)
        for(int k=0;k<=(mode==0?radius*2:0);k++){
            Hit p=h;
            p.cell[(h.axis+1)%3]+=i;
            p.cell[(h.axis+2)%3]+=j;
            if(mode==0)p.cell[h.axis]+=h.sign*(1+k);
            int x=p.cell[0],y=p.cell[1],z=p.cell[2];
            if(!inside(x,y,z))continue;
            int old=grid.material(x,y,z),next=mode==2?0:id;
            if((mode==0 && old) || (mode!=0 && !old) || old==next)continue;
            s.push_back({x,y,z,old,next});
        }
        if(s.empty())return 0;
        apply(s,true);
        redo.clear();undo.push_back(std::move(s));
        if(undo.size()>64)undo.pop_front();
        return int(undo.back().size());
    }
    opentd::Bytes encode(const World& world){
        if(world.customStart && previewSpawnBlocked(world))throw std::runtime_error("Spawn blocked");
        opentd::Bytes out;
        auto word=[&](unsigned n){for(int i=0;i<4;i++)out.push_back((n>>(i*8))&255);};
        auto tag=[&](const char* s){out.insert(out.end(),s,s+4);};
        unsigned n=0;
        for(auto id:grid.dense())if(id)++n;
        if(1096ull+4ull*n>4u*1024*1024)throw std::runtime_error("VOX exceeds 4 MiB");
        tag("VOX ");word(150);tag("MAIN");word(0);word(24+16+4*n+1036);
        tag("SIZE");word(12);word(0);word(grid.width());word(grid.height());word(grid.depth());
        tag("XYZI");word(4+4*n);word(0);word(n);
        for(int z=0;z<grid.depth();z++)for(int y=0;y<grid.height();y++)for(int x=0;x<grid.width();x++)
            if(auto id=grid.material(x,y,z))word(unsigned(x)|(unsigned(y)<<8)|(unsigned(z)<<16)|(unsigned(id)<<24));
        tag("RGBA");word(1024);word(0);
        for(int i=1;i<=255;i++){
            unsigned c=grid.color(i);
            word(0xff000000u|((c&255)<<16)|(c&0xff00)|((c>>16)&255));
        }
        word(0);
        return out;
    }
    bool previewSpawnBlocked(const World& w){
        preview.playerSize=w.playerSize;
        V feet=w.startPoint*(1/w.scale);feet.z+=.002f;
        return preview.body(grid,feet,false);
    }
};
}
