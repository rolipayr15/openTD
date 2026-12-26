// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "support.hpp"
#include <vector>
#include <stdexcept>
namespace view3d {
struct Cube { V center; float size; unsigned color; float shade; unsigned neighbors=0,bodyId=0; };
struct Fragment { Cube cube; V velocity; float life,bounce; };
struct World {

    std::vector<Cube> surface;
    std::vector<Fragment> pieces;
    unsigned revision=0;
    Support support;
    V player{},feet{},velocity{},startPoint{};
    bool customStart=false;
    bool grounded=false,crouched=false,flash=false;
    int fragileColumn=0;
    float sun=1,ambient=1,fog=1,saturation=1,userSun=1,userFog=1,userGravity=1;
    float gravity=1,jumpSpeed=15,walkSpeed=8;
    float scale=1,playerSize=1;
    int tool=-1;
    float swing=0,skyTime=0;
    int sky=0;
    bool enhanced=true,shadows=true,debris=true;
    float daylight() const {
        if(sky==3) return .5f+.5f*std::cos(skyTime*.05235988f);
        return sky==0?1.f:sky==1?.46f:0.f;
    }
    bool jumping=false;
    float stride=0,crouch=0,bob=0;
    static constexpr int maxLights=8;
    V lamps[maxLights]{},bounds{};
    int lampBody[maxLights]{};
    int lights=0;
    unsigned finish[256]{};
    float eyeHeight() const { return (2.55f-1.37f*crouch)*playerSize; }
    void spawn(const Volume& v) {
        velocity={};
        stride=crouch=bob=0; jumping=false;
        crouched=false; grounded=true;
        feet=customStart?startPoint*(1/scale):V{-5.5f,v.height()*.5f/scale,0};
        feet.z+=.002f;
        player=feet+V{0,0,eyeHeight()};
    }
    bool body(const Volume& v,V feet,bool low) {
        feet=feet*scale;
        float size=scale*playerSize;
        if(feet.z<0) return true;
        for(int x=int(floor(feet.x-.38f*size));x<=int(floor(feet.x+.38f*size));++x)
        for(int y=int(floor(feet.y-.38f*size));y<=int(floor(feet.y+.38f*size));++y)
        for(int z=int(floor(feet.z));z<=int(floor(feet.z+(low?1.5f:2.88f)*size));++z)
            if(support.occupied(v,x,y,z)) return true;
        return false;
    }
    void walk(const Volume& v,float dt,V input,bool low) {
        if(body(v,feet,crouched)) {spawn(v);return;}
        bool duck=low || (crouched && body(v,feet,false));
        crouch=std::clamp(crouch+(duck?7.f:-7.f)*dt,0.f,1.f);
        // Keep standing clearance until the camera fits in a low passage.
        crouched=duck && crouch>=.99f;
        float rate=std::min(1.f,dt*(grounded?18.f:5.f)),maxSpeed=walkSpeed*(1-.625f*crouch);
        velocity.x+=(maxSpeed*input.x-velocity.x)*rate;
        velocity.y+=(maxSpeed*input.y-velocity.y)*rate;
        if(input.z>0 && grounded && !duck) {jumping=true;velocity.z=jumpSpeed;grounded=false;}
        for(int a=0;a<2;a++) {
            V next=feet;
            (a?next.y:next.x)+=velocity[a]*dt;
            if(!body(v,next,crouched)) feet=next;
            else if(grounded && !body(v,feet+V{0,0,1.01f},crouched) &&
                    !body(v,next+V{0,0,1.01f},crouched)) feet=next+V{0,0,1.01f};
        }
        velocity.z-=32*gravity*userGravity*dt;
        V next=feet+V{0,0,velocity.z*dt};
        grounded=false;
        if(body(v,next,crouched)) {
            grounded=velocity.z<0;
            float dz=velocity.z*dt;
            for(int i=0;i<10;i++) {
                dz*=.5f;
                if(!body(v,feet+V{0,0,dz},crouched)) feet.z+=dz;
            }
            velocity.z=0;
        } else feet=next;
        float speed=std::hypot(velocity.x,velocity.y);
        if(grounded) {stride+=dt*speed*2; jumping=false;}
        bob+=((grounded?.006f*speed*std::sin(stride):0)-bob)*std::min(1.f,dt*22);
        player=feet+V{0,0,eyeHeight()};
    }
    static bool solid(const Volume& v,int x,int y,int z) {
        return x>=0 && y>=0 && z>=0 && x<v.width() && y<v.height() && z<v.depth()
            && v.material(x,y,z);
    }
    bool blocked(const Volume& v,V p,float r) {
        if(p.z<r) return true;
        for(int x=int(floor(p.x-r));x<=int(floor(p.x+r));++x)
        for(int y=int(floor(p.y-r));y<=int(floor(p.y+r));++y)
        for(int z=int(floor(p.z-r));z<=int(floor(p.z+r));++z)
            if(support.occupied(v,x,y,z)) return true;
        return false;
    }
    void rebuild(const Volume& v) {
        surface.clear(); lights=0;
        const int w=v.width(),h=v.height(),d=v.depth(),plane=w*h;
        bounds={float(w),float(h),float(d)};
        const auto& cells=v.dense();
        // Sky visibility from a compact height field, shared across all faces.
        std::vector<int> tops(plane);
        for(int i=0;i<plane*d;i++) if(cells[i] && !support.owner(i)) tops[i%plane]=i/plane+1;
        unsigned exposed=0;
        for(int z=0;z<d;++z) for(int y=0;y<h;++y) for(int x=0;x<w;++x) {
            const int column=y*w+x,index=z*plane+column;
            int id=cells[index];
            if(!id) continue;
            bool interior=x && y && z && x<w-1 && y<h-1 && z<d-1;
            int bodyId=support.owner(index);
            auto joined=[&](int i){return cells[i] && support.owner(i)==bodyId;};
            if((interior || (!z && d>1 && x && x<w-1 && y && y<h-1)) &&
                joined(index-1) && joined(index+1) && joined(index-w) && joined(index+w) &&
                (!z || joined(index-plane)) && joined(index+plane)) continue;

            V center{x+.5f,y+.5f,z+.5f};
            unsigned color=v.color(id);
            if(color==0xffffcd4bu && lights<maxLights) {
                bool near=false;
                for(int l=0;l<lights;l++) {
                    V delta=lamps[l]+center*(-1);
                    near|=delta.x*delta.x+delta.y*delta.y+delta.z*delta.z<100;
                }
                if(!near) {
                    lampBody[lights]=bodyId;
                    lamps[lights++]=center;
                }
            }
            if(!color) color=0xff808080u | ((id*7919)&0x7f7f7f);
            color=(color&0xffffffu)|(finish[id]<<24);
            float shade=1;
            for(int radius:{2,8}) {
                auto sky=[&](int i){shade-=.082f*std::clamp((tops[i]-z-1.f)/radius,0.f,1.f);};
                if(x>=radius) sky(column-radius);
                if(x+radius<w) sky(column+radius);
                if(y>=radius) sky(column-radius*w);
                if(y+radius<h) sky(column+radius*w);
            }
            unsigned mask=0;
            for(int dz=-1;dz<=1;++dz) for(int dy=-1;dy<=1;++dy) for(int dx=-1;dx<=1;++dx) {
                if(!interior && (x+dx<0 || y+dy<0 || z+dz<0 || x+dx>=w || y+dy>=h || z+dz>=d)) continue;
                int at=index+dx+dy*w+dz*plane;
                if(cells[at] && support.owner(at)==bodyId) mask|=1u<<(13+dx+3*dy+9*dz);
            }
            constexpr unsigned sides=(1u<<14)|(1u<<12)|(1u<<16)|(1u<<10)|(1u<<22)|(1u<<4);
            if(((mask|(z==0?1u<<4:0))&sides)==sides)continue;
            if(++exposed>120000) throw std::runtime_error("GPU: over 120000 surface voxels");
            // Emit only exposed faces. Bits 27..29 encode axis and sign.
            constexpr int bits[]={14,12,16,10,22,4};
            for(unsigned face=0;face<6;face++) {
                if(mask&(1u<<bits[face])) continue;
                if(z==0 && face==5) continue;
                surface.push_back({center,1,color,shade,mask|(face<<27),unsigned(bodyId)});
            }
        }
        ++revision;
    }
    void shatter(const Volume& v,Hit h) {
        if(!debris)return;
        V normal{0,0,0};
        if(h.axis==0) normal.x=h.sign;
        if(h.axis==1) normal.y=h.sign;
        if(h.axis==2) normal.z=h.sign;
        V p{h.cell[0]+.5f,h.cell[1]+.5f,h.cell[2]+.5f};
        // Launch velocity scales with the square root of gravity for equal
        // travel in voxel cells. Hard surfaces retain more normal velocity.
        float bounce=finish[h.id]==1?.48f:finish[h.id]==3?.17f:.32f;
        float speed=std::sqrt(scale);
        const auto& parent=support.bodies[support.owner(v,h)];
        p=parent.point(p);
        normal=parent.axes.apply(normal);
        for(int k=0;k<8;++k) {
            V dir{k&1?1.f:-1.f,k&2?1.f:-1.f,k&4?1.f:-1.f};
            if(pieces.size()>=256) pieces.erase(pieces.begin());
            pieces.push_back({{p+dir*.21f,.31f,v.color(h.id),1},
                parent.speedAt(p)+(normal*5+dir*2.7f+V{0,0,3})*speed,3.f+.1f*k,bounce});
        }
    }
    void move(const Volume& v,V& p,V& velocity,float r,float dt,float bounce) {
        for(int axis=0;axis<3;++axis) {
            V q=p;
            float& speed=axis==0?velocity.x:axis==1?velocity.y:velocity.z;
            (axis==0?q.x:axis==1?q.y:q.z)+=speed*dt;
            if(blocked(v,q,r)) {
                if(axis==2 && speed<0) {velocity.x*=.8f; velocity.y*=.8f;}
                speed=std::abs(speed)<.6f?0.f:-speed*bounce;
            } else p=q;
        }
    }
    float damageDelay=0;
    bool damagePending=false;
    void advance(Volume& v,float dt,V motion,bool low=false) {
        dt=std::clamp(dt,0.f,.08f);
        skyTime=sky==3?skyTime+dt:0;
        support.advance(v,dt,scale,gravity*userGravity,finish);
        if(!support.chipped.empty()){
            int w=v.width(),h=v.height();
            if(debris)for(auto chip:support.chipped){
                int k=chip.index;
                V q{k%w+.5f,k/w%h+.5f,k/(w*h)+.5f};
                const auto& parent=support.bodies[support.owner(k)];
                V p=parent.point(q);
                // Bias fragments sideways, away from the crushing surfaces.
                V side=unit(cross(chip.normal,std::abs(chip.normal.z)>.8f?V{1,0,0}:V{0,0,1}));
                V up=cross(chip.normal,side);
                for(int n=0;n<3;n++){
                    float angle=k*.013f+n*2.0944f;
                    V dir=side*std::cos(angle)+up*std::sin(angle);
                    float kick=std::min(22.f,chip.speed*.46f);
                    V velocity=dir*kick+chip.normal*(kick*.2f)+V{0,0,kick*.42f}
                        +limitLength(parent.speedAt(p),12)*.4f;
                    if(pieces.size()>=256)pieces.erase(pieces.begin());
                    pieces.push_back({{p+dir*.42f,n==0?.58f:.32f,v.color(chip.material),1},
                        velocity,1.4f+n*.25f,.31f});
                }
            }
            damagePending=true;
            support.chipped.clear();
        }
        // The narrow phase already ignores erased cells. Coalesce successive
        // hits for up to 50 ms before splitting bodies and rebuilding the mesh.
        damageDelay=std::max(0.f,damageDelay-dt);
        if(damagePending && (damageDelay==0 || !support.active())){
            damagePending=false;
            damageDelay=.05f;
            ++support.fractured;
            support.scan(v,finish);
            rebuild(v);
        }
        while(dt>0) {
            float t=std::min(dt,1.f/120);
            dt-=t;
            walk(v,t,motion,low);
            motion.z=0;
            for(auto& f:pieces) {
                f.velocity.z-=32*gravity*userGravity*scale*t;
                move(v,f.cube.center,f.velocity,f.cube.size*.5f,t,f.bounce);
                f.life-=t;
            }
        }
        pieces.erase(std::remove_if(pieces.begin(),pieces.end(),[](auto& f){return f.life<=0;}),pieces.end());
    }
};
}
