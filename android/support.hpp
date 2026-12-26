// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "rigid.hpp"
#include <stdexcept>
namespace view3d {
struct Support {
    static constexpr int maxBodies=48;
    std::vector<unsigned char> moving;
    std::vector<Rigid> bodies{1};
    std::vector<Contact> contacts;
    unsigned revision=0;
    int bearing=0,supportedPads=0,landed=0,impacts=0,discarded=0;
    float clock=0,peakSpin=0;
    int active() const {
        int n=0;
        for(auto& b:bodies) if(b.invMass && !b.asleep)n+=b.count;
        return n;
    }
    int owner(int index) const {return moving.empty()?0:moving[index];}
    int owner(const Volume& v,const Hit& h) const {
        return owner((h.cell[2]*v.height()+h.cell[1])*v.width()+h.cell[0]);
    }
    Hit ray(const Volume& v,V p,V d) const {
        Hit result{};
        for(size_t i=0;i<bodies.size();i++){
            auto& b=bodies[i];
            Hit h=trace(v,b.local(p),b.axes.inverse(d),moving.empty()?nullptr:moving.data(),int(i));
            if(h.id && (!result.id || h.t<result.t))result=h;
        }
        return result;
    }
    bool cell(const Volume& v,int x,int y,int z,int id) const {
        if(x<0 || y<0 || z<0 || x>=v.width() || y>=v.height() || z>=v.depth())return false;
        int i=(z*v.height()+y)*v.width()+x;
        return v.dense()[i] && owner(i)==id;
    }
    bool occupied(const Volume& v,int x,int y,int z) const {
        if(cell(v,x,y,z,0))return true;
        V p{x+.5f,y+.5f,z+.5f};
        for(size_t i=1;i<bodies.size();++i) {
            const Rigid& b=bodies[i];
            V delta=p-b.position;
            if(dot(delta,delta)>b.radius*b.radius)continue;
            V q=b.local(p);
            if(cell(v,int(floor(q.x)),int(floor(q.y)),int(floor(q.z)),int(i)))return true;
        }
        return false;
    }

    // Repartition after edits, preserving transforms and momentum of every
    // old component. A bearing carries pressure but does not weld its top.
    void scan(Volume& v,const unsigned* finish,V hit={},V direction={},float power=0) {
        int w=v.width(),h=v.height(),plane=w*h,n=plane*v.depth();
        auto old=std::move(bodies);
        auto previous=std::move(moving);
        bodies.clear(); bodies.emplace_back();
        moving.assign(n,0);
        auto pending=v.dense();
        std::vector<int> queue;
        auto visit=[&](int i){
            if(pending[i]) {pending[i]=0;queue.push_back(i);}
        };
        auto flood=[&](){
            for(size_t k=0;k<queue.size();k++){
                int i=queue[k],x=i%w,y=i/w%h;
                if(x)visit(i-1);
                if(x+1<w)visit(i+1);
                if(y)visit(i-w);
                if(y+1<h)visit(i+w);
                if(i>=plane && v.dense()[i-plane]!=bearing)visit(i-plane);
                if(i+plane<n && v.dense()[i]!=bearing)visit(i+plane);
            }
        };
        for(int i=0;i<plane;i++)visit(i);
        flood();
        supportedPads=0;
        if(bearing)for(int j:queue)if(v.dense()[j]==bearing)++supportedPads;
        auto center=[&](int i)->V{return {i%w+.5f,i/w%h+.5f,i/plane+.5f};};
        auto weight=[&](int i){return finish[v.dense()[i]]==1?2.5f:1.f;};
        // Keep the largest components when many tiny splinters detach.
        std::vector<std::vector<int>> groups;
        for(int i=plane;i<n;i++)if(pending[i]){
            queue.clear(); visit(i); flood();
            if(groups.size()==maxBodies) {
                auto small=std::min_element(groups.begin(),groups.end(),[](auto& a,auto& b){return a.size()<b.size();});
                if(small->size()<queue.size())small->swap(queue);
                for(int j:queue)v.erase(j%w,j/w%h,j/plane);
                discarded+=int(queue.size());
            } else groups.push_back(queue);
        }
        for(const auto& part:groups){
            int id=int(bodies.size());
            bodies.emplace_back();
            Rigid& b=bodies.back();
            auto& source=old[previous.empty()?0:previous[part.front()]];
            b.count=int(part.size());
            double mass=0,cx=0,cy=0,cz=0;
            for(int j:part){
                moving[j]=static_cast<unsigned char>(id);
                V p=center(j);
                float m=weight(j);
                mass+=m;cx+=p.x*m;cy+=p.y*m;cz+=p.z*m;
            }
            b.pivot={float(cx/mass),float(cy/mass),float(cz/mass)};
            b.axes=source.axes;
            b.position=source.point(b.pivot);
            b.velocity=source.speedAt(b.position);
            b.spin=source.spin;
            b.landed=source.landed;
            b.invMass=float(1/mass);
            V inertia{};
            float nearest=1e20f;
            V point{};
            for(int j:part){
                V p=center(j),r=p-b.pivot;
                float r2=dot(r,r);
                b.radius=std::max(b.radius,r2);
                inertia=inertia+V{r2-r.x*r.x+1.f/6,r2-r.y*r.y+1.f/6,r2-r.z*r.z+1.f/6}*weight(j);
                if(j%w && (j+1)%w && j/w%h && (j/w+1)%h && j+plane<n &&
                    moving[j-1]==id && moving[j+1]==id && moving[j-w]==id &&
                    moving[j+w]==id && moving[j-plane]==id && moving[j+plane]==id)continue;
                b.skin.push_back(p);
                V diff=b.point(p)-hit;
                if(dot(diff,diff)<nearest){nearest=dot(diff,diff);point=b.point(p);}
            }
            b.radius=std::sqrt(b.radius)+1;
            b.invInertia={1/inertia.x,1/inertia.y,1/inertia.z};
            if(nearest<32 && power>0) {
                b.push(point,direction*std::min(power,float(mass)*24));
            }
        }
        ++revision;
    }

    // Closing speed at the contact, including angular motion. A small chip
    // transfers less energy than a beam. Strength is in scene units per second.
    float strength[256]{};
    struct Chip {int index; V normal;float speed;int material;};
    std::vector<Chip> chipped;
    int fractured=0,broken=0;
    float threshold(unsigned id,const unsigned* finish) const {
        if(strength[id])return strength[id];
        return finish[id]==1?28.f:finish[id]==3?3.f:finish[id]==4?5.f:16.f;
    }
    bool fracture(Volume& v,int index,int body,V normal,float speed,const unsigned* finish,float scale){
        int w=v.width(),h=v.height(),plane=w*h;
        int x=index%w,y=index/w%h,z=index/plane;
        if(!z || !v.dense()[index])return false;
        float ratio=speed/threshold(v.dense()[index],finish);
        if(ratio<1)return false;
        int r=ratio>2?2:1;
        for(int dz=-r;dz<=r;dz++)for(int dy=-r;dy<=r;dy++)for(int dx=-r;dx<=r;dx++){
            int d=dx*dx+dy*dy+dz*dz;
            if(d>r*r || z+dz<=0 || !cell(v,x+dx,y+dy,z+dz,body))continue;
            int k=index+dx+dy*w+dz*plane;
            unsigned id=v.dense()[k];
            if(speed<threshold(id,finish)*(1+.12f*d))continue;
            if(chipped.size()>=64)return !v.dense()[index];
            if(v.erase(x+dx,y+dy,z+dz)){
                chipped.push_back({k,normal,speed*scale,int(id)});
                ++broken;
            }
        }
        return !v.dense()[index];
    }

    void collide(Volume& v,int i,int j,float dt,const unsigned* finish,float scale){
        Rigid &a=bodies[i],&b=bodies[j];
        if(j) {
            V d=a.position-b.position;
            float reach=a.radius+b.radius;
            if(dot(d,d)>reach*reach)return;
        }
        const size_t base=contacts.size();
        int first=-1;
        auto contact=[&](V p,V n,float depth,int other=-1){
            if(depth<=0)return;
            if(!v.dense()[first])return;
            if(other>=0 && chipped.size()<64){
                float closing=dot(b.speedAt(p)-a.speedAt(p),n);
                if(closing>0){
                    float speed=closing/(scale*std::sqrt(1+5*(a.invMass+b.invMass)));
                    float ta=threshold(v.dense()[first],finish),tb=threshold(v.dense()[other],finish);
                    if(tb<=ta && fracture(v,other,j,n,speed,finish,scale))return;
                    if(fracture(v,first,i,n*(-1),speed,finish,scale))return;
                }
            }
            contacts.emplace_back(a,b,p,n,depth,dt);
            a.touched=b.touched=true;
        };
        for(V local:a.skin){
            auto index=[&](int x,int y,int z){return (z*v.height()+y)*v.width()+x;};
            first=index(int(local.x),int(local.y),int(local.z));
            if(!v.dense()[first])continue;
            V p=a.point(local);
            if(!j && p.z<.5f)contact(p,V{0,0,1},.5f-p.z);
            V q=j?b.local(p):p;
            int x=int(floor(q.x)),y=int(floor(q.y)),z=int(floor(q.z));
            V f=q-V{float(x),float(y),float(z)};
            // A rounded voxel against the nearest face of the other grid.
            bool inside=cell(v,x,y,z,j);
            float best=2;
            V escape{};
            for(int k=0;k<3;k++){
                int s=f[k]<.5f?-1:1;
                float dist=s<0?f[k]:1-f[k];
                if(dist>=.5f && !inside)continue;
                V axis{k==0?float(s):0,k==1?float(s):0,k==2?float(s):0};
                bool neighbor=cell(v,x+(k==0?s:0),y+(k==1?s:0),z+(k==2?s:0),j);
                if(inside){
                    if(!neighbor && dist<best){best=dist;escape=axis;}
                } else if(neighbor) {
                    V n=b.axes.apply(axis)*(-1);
                    contact(p-n*.5f,n,.5f-dist,index(x+(k==0?s:0),y+(k==1?s:0),z+(k==2?s:0)));
                }
            }
            if(inside && best<2)contact(p,b.axes.apply(escape),best+.5f,index(x,y,z));
        }
        size_t count=contacts.size()-base;
        if(!count)return;
        // Distribute the solver budget across both ends of a long span.
        if(count>64){
            for(size_t k=0;k<64;k++)contacts[base+k]=contacts[base+k*count/64];
            contacts.erase(contacts.begin()+base+64,contacts.end());
        }
        if(j && a.asleep!=b.asleep && std::max(a.motion(),b.motion())>6.f){
            if(a.asleep)a.quiet=0;
            if(b.asleep)b.quiet=0;
            a.asleep=b.asleep=false;
        }
    }
    void advance(Volume& v,float dt,float scale,float gravity,const unsigned* finish){
        if(!active())return;
        constexpr float step=1.f/120;
        clock+=dt;
        while(clock>=step){
            clock-=step;
            ++revision;
            contacts.clear();
            for(size_t i=1;i<bodies.size();i++)bodies[i].accelerate(step,32*scale*gravity);
            for(size_t i=1;i<bodies.size();i++){
                if(!bodies[i].asleep)collide(v,int(i),0,step,finish,scale);
                for(size_t j=1;j<i;j++){
                    if(bodies[i].asleep && bodies[j].asleep)continue;
                    if(bodies[i].skin.size()<bodies[j].skin.size())collide(v,int(i),int(j),step,finish,scale);
                    else collide(v,int(j),int(i),step,finish,scale);
                }
            }
            for(int k=0;k<12;k++)for(auto& c:contacts)c.solve();
            for(size_t i=1;i<bodies.size();i++){
                auto& b=bodies[i];
                if(b.asleep){b.velocity=b.spin={};continue;}
                b.integrate(step);
                peakSpin=std::max(peakSpin,norm(b.spin));
                if(!b.landed && b.touched && norm(b.position-b.pivot)>.7f){
                    b.landed=true; landed+=b.count; ++impacts;
                }
                if(b.touched && b.motion()<2.4f)b.quiet+=step;
                else if(b.motion()>7.f)b.quiet=0;
                else b.quiet=std::max(0.f,b.quiet-step*.5f);
                if(b.quiet>.32f){
                    b.asleep=true;b.velocity=b.spin={};
                }
            }
        }
    }
};
}
