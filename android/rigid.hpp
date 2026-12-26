// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "ray.hpp"
namespace view3d {
inline float dot(V a,V b){ return a.x*b.x+a.y*b.y+a.z*b.z; }
inline V cross(V a,V b){return {a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x};}
inline float norm(V v){return std::sqrt(dot(v,v));}
inline V unit(V v){return v*(1/std::max(.000001f,norm(v)));}
inline V limitLength(V v,float limit){return dot(v,v)>limit*limit?unit(v)*limit:v;}
struct Basis {
    V x{1,0,0},y{0,1,0},z{0,0,1};
    V apply(V v) const {return x*v.x+y*v.y+z*v.z;}
    V inverse(V v) const {return {dot(x,v),dot(y,v),dot(z,v)};}
    void rotate(V w) {
        x=unit(x+cross(w,x));
        z=unit(cross(x,y+cross(w,y)));
        y=cross(z,x);
    }
};
struct Rigid {
    // All cells stay in their original local lattice. Only the pose moves.
    Basis axes;
    V pivot{},position{},velocity{},spin{},invInertia{};
    float invMass=0,radius=0,quiet=0;
    int count=0;
    bool asleep=false,landed=false,touched=false;
    std::vector<V> skin;
    V point(V p) const {return position+axes.apply(p-pivot);}
    V local(V p) const {return pivot+axes.inverse(p-position);}
    V speedAt(V p) const {return velocity+cross(spin,p-position);}
    V inertia(V torque) const {
        V t=axes.inverse(torque);
        return axes.apply({t.x*invInertia.x,t.y*invInertia.y,t.z*invInertia.z});
    }
    float response(V p,V n) const {
        V torque=cross(p-position,n);
        return invMass+dot(torque,inertia(torque));
    }
    void push(V p,V impulse) {
        if(invMass==0)return;
        velocity=velocity+impulse*invMass;
        spin=spin+inertia(cross(p-position,impulse));
    }
    float motion() const {return norm(velocity)+norm(spin)*radius;}
    void accelerate(float dt,float gravity){
        touched=false;
        if(asleep)return;
        velocity.z-=gravity*dt;
        velocity=limitLength(velocity,78);
        spin=limitLength(spin*(1-.38f*dt),std::min(12.f,75.f/radius));
    }
    void integrate(float dt){
        if(asleep)return;
        position=position+velocity*dt;
        axes.rotate(spin*dt);
    }
};
// Accumulated sequential impulses at voxel contacts. The tangential impulse
// is clamped by Coulomb friction. Body zero has infinite mass.
struct Contact {
    Rigid *a,*b;
    V point,normal;
    float target,normalMass,load=0;
    V friction{};
    Contact(Rigid& first,Rigid& second,V p,V n,float depth,float dt):
        a(&first),b(&second),point(p),normal(n) {
        float speed=dot(first.speedAt(p)-second.speedAt(p),n);
        target=std::min(9.f,.18f*std::max(0.f,depth-.016f)/dt);
        if(speed<-8) target=std::max(target,-.12f*speed);
        normalMass=1/(first.response(p,n)+second.response(p,n));
    }
    void solve(){
        V rel=a->speedAt(point)-b->speedAt(point);
        float vn=dot(rel,normal);
        float force=std::max(-load,(target-vn)*normalMass);
        load+=force;
        V tangent=rel-normal*vn;
        V next=friction;
        if(dot(tangent,tangent)>.000001f){
            V t=unit(tangent);
            next=limitLength(friction-tangent*(1/(a->response(point,t)+b->response(point,t))),load*.61f);
        }
        V impulse=normal*force+(next-friction);
        friction=next;
        a->push(point,impulse); b->push(point,impulse*(-1));
    }
};
}
