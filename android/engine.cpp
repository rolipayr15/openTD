#include <cstring>
// SPDX-License-Identifier: GPL-3.0-only
#include "world.hpp"
#include <mutex>
using namespace view3d;
#include <cstdlib>
#include <memory>
#include <stdexcept>
#include <string>
extern "C" {
#include "lua.h"
#include "lauxlib.h"
}
using namespace opentd;
static std::unique_ptr<Volume> model;
static World world;
static std::mutex guard;
static Camera camera(float yaw,float pitch,float zoom,bool first) {
    Camera c(*model,yaw,pitch,first?1.24f:zoom);
    if(first) c.eye=(world.player+V{0,0,world.bob})*world.scale;
    return c;
}
static lua_State* vm;
static size_t used;
static int removed;
static std::string objective;

static void* allocate(void*, void* p, size_t old, size_t n) {
    size_t base = used - (p ? old : 0);
    if (!n) { free(p); used=base; return nullptr; }
    if (n > 4*1024*1024-base) return nullptr;
    void* result = realloc(p,n);
    if (result) used=base+n;
    return result;
}
static void limit(lua_State* L, lua_Debug*) {
    luaL_error(L,"Instruction limit");
}
static int getInt(lua_State* L) {
    const char* key=luaL_checkstring(L,1);
    if(!strcmp(key,"level.removed")) lua_pushinteger(L,removed);
    else if(!strcmp(key,"level.falling")) lua_pushinteger(L,world.support.falling.size());
    else if(!strcmp(key,"level.landed")) lua_pushinteger(L,world.support.landed);
    else return luaL_error(L,"Unsupported GetInt key");
    return 1;
}
static int setString(lua_State* L) {
    if (std::string(luaL_checkstring(L,1))!="level.objective")
        return luaL_error(L,"Unsupported SetString key");
    size_t n;
    const char* s=luaL_checklstring(L,2,&n);
    if (n>512) return luaL_error(L,"Objective too long");
    objective.assign(s,n);
    return 0;
}
static void check(int status) {
    if (status) {
        const char* msg=lua_type(vm,-1)==LUA_TSTRING?lua_tostring(vm,-1):nullptr;
        throw std::runtime_error(msg?msg:"Lua error");
    }
}
static void call(const char* name, double dt=-1) {
    lua_sethook(vm,limit,LUA_MASKCOUNT,50000);
    lua_getglobal(vm,name);
    if (lua_isnil(vm,-1)) {lua_pop(vm,1); return;}
    if (dt>=0) lua_pushnumber(vm,dt);
    check(lua_pcall(vm,dt>=0,0,0));
}
static void stop() {
    if (vm) lua_close(vm);
    vm=nullptr;
    model.reset();
    world=World{};
}
static void start(const Bytes& vox,const std::string& code) {
    stop();
    model=std::make_unique<Volume>(Volume::load(vox));
    if (model->height()>192 || model->depth()>96)
        throw std::runtime_error("Preview limit Y/Z: 192/96");

    removed=0;
    objective="Коснись блока, чтобы убрать его";
    if (code.find(char(27))!=std::string::npos) throw std::runtime_error("Text Lua only");
    vm=lua_newstate(allocate,nullptr);
    if (!vm) throw std::runtime_error("Lua allocation");
    lua_register(vm,"GetPlayerCrouch",[](lua_State* L){lua_pushnumber(L,world.crouch);return 1;});
    lua_register(vm,"IsPlayerGrounded",[](lua_State* L){lua_pushboolean(L,world.grounded);return 1;});
    lua_register(vm,"IsPlayerJumping",[](lua_State* L){lua_pushboolean(L,world.jumping);return 1;});
    lua_register(vm,"SetGridScale",[](lua_State* L){
        double n=luaL_checknumber(L,1);
        if(world.revision || !(n>=1 && n<=6 && n==std::floor(n)))
            return luaL_error(L,"SetGridScale requires 1..6 on load");
        world.scale=float(n);
        return 0;
    });
    lua_register(vm,"SetPlayerSize",[](lua_State* L){
        double ratio=luaL_checknumber(L,1);
        if(world.revision || !(ratio>=.75 && ratio<=2))
            return luaL_error(L,"Invalid player size");
        world.playerSize=float(ratio);
        return 0;
    });
    lua_register(vm,"SetFinish",[](lua_State* L){
        double id=luaL_checknumber(L,1);
        double kind=luaL_checknumber(L,2);
        if(world.revision || !(id>=1 && id<=255 && kind>=0 && kind<=4 && id==int(id) && kind==int(kind)))
            return luaL_error(L,"Invalid material finish");
        world.finish[int(id)]=unsigned(kind);
        return 0;
    });
    lua_register(vm,"SetStart",([](lua_State* L){
        double x=luaL_checknumber(L,1),y=luaL_checknumber(L,2),z=luaL_checknumber(L,3);
        if(world.revision || !(x>=0 && x<model->width() && y>=0 && y<model->height() && z>=0 && z<=model->depth()))
            return luaL_error(L,"Invalid grid spawn");
        world.startPoint={float(x),float(y),float(z)};
        world.customStart=true;
        return 0;
    }));
    lua_register(vm,"SetBreakColumn",[](lua_State* L){
        double id=luaL_checknumber(L,1);
        if(!(id>=1 && id<=255 && id==std::floor(id))) return luaL_error(L,"Invalid material");
        world.fragileColumn=int(id);
        return 0;
    });
    lua_register(vm,"GetInt",getInt);
    lua_register(vm,"SetString",setString);
    // Keep callback keys alive even when a script reaches its memory limit.
    lua_pushliteral(vm,"init");
    lua_pushliteral(vm,"tick");
    check(luaL_loadbuffer(vm,code.data(),code.size(),"@main.lua"));
    lua_sethook(vm,limit,LUA_MASKCOUNT,50000);
    check(lua_pcall(vm,0,0,0));
    call("init");
    world.spawn(*model);
    if(world.customStart && world.body(*model,world.feet,false)) throw std::runtime_error("Spawn blocked");
    world.rebuild(*model);
}
static bool tap(const Camera& camera,float u,float v,int tool=0,bool first=false) {
    auto ray=camera.ray(u,v);
    auto h=trace(*model,camera.eye,ray);
    float length=std::sqrt(ray.x*ray.x+ray.y*ray.y+ray.z*ray.z);
    if(!h.id || (first && h.t*length>world.scale*(tool==1?32.f:tool==2?7.f:13.f))) return false;
    auto strike=[&](Hit hit){
        if(!hit.id || !model->erase(hit.cell[0],hit.cell[1],hit.cell[2])) return;
        world.shatter(*model,hit);
        ++removed;
        if(hit.id==world.fragileColumn) for(int step:{-1,1}) {
            Hit part=hit;
            int x=part.cell[0],y=part.cell[1];
            for(int z=part.cell[2]+step;World::solid(*model,x,y,z) && model->material(x,y,z)==part.id;z+=step) {
                part.cell[2]=z;
                model->erase(x,y,z);
                world.shatter(*model,part);
                ++removed;
            }
        }
    };
    strike(h);
    if(world.scale>1 && tool!=0) {
        // Drill through a narrow channel, or crush a sphere around impact.
        int r=tool==1?2:3;
        for(int i=-r;i<=r;i++) for(int j=-r;j<=r;j++)
        for(int k=tool==1?0:-r;k<=(tool==1?7:r);k++) {
            if(i*i+j*j+(tool==1?0:k*k)> (tool==1?2:r*r)) continue;
            Hit part=h;
            part.cell[(h.axis+1)%3]+=i;
            part.cell[(h.axis+2)%3]+=j;
            part.cell[h.axis]-=k*h.sign;
            int x=part.cell[0],y=part.cell[1],z=part.cell[2];
            if(World::solid(*model,x,y,z)) {part.id=model->material(x,y,z);strike(part);}
        }
    } else if(tool==1) {
        for(int i=0;i<4;i++) {
            Hit next=trace(*model,camera.eye,ray);
            if(!next.id || (next.t-h.t)*length>4.1f) break;
            strike(next);
        }
    } else if(tool==2) {
        for(int a=0;a<3;++a) for(int step:{-1,1}) {
            Hit near=h;
            near.cell[a]+=step;
            int x=near.cell[0],y=near.cell[1],z=near.cell[2];
            if(World::solid(*model,x,y,z)) {near.id=model->material(x,y,z);strike(near);}
        }
    }
    world.support.scan(*model,true);
    world.rebuild(*model);
    return true;
}
#ifdef HOST
#include <fstream>
#include <cassert>
static Bytes read(const char* f) {
    std::ifstream s(f,std::ios::binary);
    return Bytes(std::istreambuf_iterator<char>(s),{});
}
int main() {
    auto vox=read("beacon.vox"), script=read("demo/main.lua");
    start(vox,std::string(script.begin(),script.end()));
    assert(!trace(*model,{-1,-1,0},{1,0,0}).id);
    assert(trace(*model,{-1,10.5,1.5},{1,0,0}).cell[0]==0);
    assert(trace(*model,{22,10.5,1.5},{-1,0,0}).cell[0]==20);
    assert(trace(*model,{10.5,10.5,30},{0,0,-1}).cell[2]==23);
    for(int i=0;i<200;++i) world.advance(*model,.016f,{1,0,i==22?1.f:0.f});
    assert(world.player.x>0 && world.player.x<6 && !World::blocked(*model,world.player,.35f));
    auto fps=camera(0,0,1,true);
    assert(trace(*model,fps.eye,fps.forward).id);
    world.spawn(*model);
    for (int i=0;i<12;i++) {
        Camera c(*model,i*.52f,.35f,1.85f);
        Hit h=trace(*model,c.eye,c.ray(0,0));
        assert(h.id && tap(c,0,0));
        assert(!model->material(h.cell[0],h.cell[1],h.cell[2]));
        assert(world.pieces.size()==8u*(i+1));
        assert(!tap(c,8,8));
        call("tick",0.1);
    }
    for(int i=0;i<250;++i) {
        world.advance(*model,.02f,{});
        for(auto& f:world.pieces) assert(f.cube.center.z>=.15f);
    }
    assert(world.pieces.empty());
    int pixels[101*101];
    draw(*model,{*model,0,.4f,1.85f},101,101,true,pixels);
    assert(pixels[0]!=pixels[5100]);
    assert(removed==12 && objective.find("выполнено")!=std::string::npos);
    auto bridge=read("bridge.vox"), task=read("main.lua");
    start(bridge,std::string(task.begin(),task.end()));
    for(int i=0;i<200;i++) world.advance(*model,.02,{1,0,0});
    assert(world.player.x>24 && world.player.x<25);
    for(int i=0;i<45;i++) world.advance(*model,.02,{1,0,0},true);
    assert(world.player.x>25 && world.crouched);
    for(int i=0;i<100;i++) world.advance(*model,.02,{1,0,0});
    assert(world.player.x>32 && world.player.x<33 && !world.crouched);
    for(int i=0;i<40;i++) world.advance(*model,.02,{1,0,i==0?1.f:0.f});
    assert(world.player.x>34);
    world.spawn(*model);
    auto aim=camera(0,0,1,true);
    assert(world.scale==4 && world.playerSize==1.5f && world.customStart && world.finish[38]==2);
    world.support.scan(*model,true);
    assert(world.support.falling.empty());
    for(float y:{41.5f,113.5f}) {
        auto aimPoint=V{80.1f,y,16.5f};
        assert(trace(*model,aim.eye,aimPoint+aim.eye*(-1)).id==11);
    }
    for(float y:{40.5f,112.5f}) {
        aim.eye={10,y+1,16.5f};
        assert(!tap(aim,0,0,0,true));
        assert(tap(aim,0,0,1,true));
        assert(model->material(80,int(y)+3,16));
        assert(world.pieces.back().bounce>.4f);
        assert(world.support.falling.size()<3000);
        aim.eye.y=y+3;
        assert(tap(aim,0,0,1,true));
    }
    assert(world.support.falling.size()>3000);
    call("tick",.1);
    assert(objective.find("падает")!=std::string::npos);
    for(int i=0;i<120;++i) world.advance(*model,1.f/60,{});
    call("tick",.1);
    assert(world.support.falling.empty() && model->material(80,78,35));
    assert(!model->material(80,78,38));
    assert(objective.find("выполнено")!=std::string::npos);
    float rest=world.player.z;
    world.advance(*model,.05,{0,0,1});
    assert(world.player.z>rest && world.jumping);
    float vz=world.velocity.z;
    world.advance(*model,.02,{0,0,1});
    assert(world.velocity.z<vz);
    for(int i=0;i<80;i++) world.advance(*model,.02,{});
    assert(world.grounded);
    world.advance(*model,.02,{},true);
    assert(world.crouch>0 && world.crouch<1 && world.player.z<rest);
    for(int i=0;i<10;i++) world.advance(*model,.02,{},true);
    assert(world.crouched && world.crouch==1);
    world.feet={12.5f,19.5f,1.001f};
    assert(model->place(50,78,14,2));
    world.advance(*model,.02,{});
    assert(world.crouched);
    model->erase(50,78,14);
    world.advance(*model,.02,{});
    assert(!world.crouched);
    aim.eye={61,78,33};
    int before=removed;
    assert(tap(aim,0,0,2,true) && removed>before+1);
    for (auto s:{"SetFinish(1,9)","SetStart(-1,0,0)","while true do end","os.execute('test')","local a={} while true do a={a,a,a,a,a,a,a,a} end","\033Lua"}) {
        try {start(vox,s); assert(false);} catch(const std::runtime_error&) {}
    }
    stop();
    assert(!used);
}
#else
#include <jni.h>
#include "gpu.hpp"
static thread_local Gpu gpu;
static Bytes bytes(JNIEnv* env,jbyteArray a) {
    Bytes b(env->GetArrayLength(a));
    if (!b.empty()) env->GetByteArrayRegion(a,0,b.size(),(jbyte*)b.data());
    return b;
}
static jbyteArray output(JNIEnv* env,const std::string& s) {
    auto a=env->NewByteArray(s.size());
    if (a && s.size()) env->SetByteArrayRegion(a,0,s.size(),(const jbyte*)s.data());
    return a;
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_org_opentd_beta_Home_run(
    JNIEnv* env,jobject,jbyteArray vox,jbyteArray code,jintArray frame,jfloatArray touch,jdouble dt) {
    std::lock_guard<std::mutex> lock(guard);
    try {
        if (!frame) {stop(); return nullptr;}
        if (vox) {
            auto script=bytes(env,code);
            start(bytes(env,vox),std::string(script.begin(),script.end()));
        }
        if (!model || !vm) throw std::runtime_error("No scene");
        if (touch) {
            float a[7];
            env->GetFloatArrayRegion(touch,0,7,a);
            tap(camera(a[0],a[1],a[2],a[5]!=0),a[3],a[4],int(a[6]),a[5]!=0);
        }
        call("tick",dt);
        if (vox || touch) {
            jint stats[]={model->width(),model->height(),model->depth(),removed,int(world.surface.size()),int(world.support.falling.size())};
            env->SetIntArrayRegion(frame,0,6,stats);
        }
        return output(env,objective);
    } catch (const std::exception& e) {
        stop();
        return output(env,std::string(1,'\0')+e.what());
    }
}
extern "C" JNIEXPORT jstring JNICALL Java_org_opentd_beta_Home_render(
    JNIEnv* env,jobject,jint w,jint h,jfloatArray input,jfloat dt,jboolean init) {
    std::lock_guard<std::mutex> lock(guard);
    try {
        if(init) { gpu.init(); return nullptr; }
        if(!model || !w || !h) return nullptr;
        float a[14];
        env->GetFloatArrayRegion(input,0,14,a);
        if(a[7]) world.spawn(*model);
        bool first=a[3]!=0;
        V motion{};
        if(first) {
            float c=std::cos(a[0]),s=std::sin(a[0]);
            motion={c*a[4]+s*a[5],s*a[4]-c*a[5],a[6]};
        }
        world.flash=a[9]!=0;
        world.tool=first?int(a[10]):-1; world.swing=a[11];
        world.sky=int(a[12]);
        world.enhanced=a[13]!=0;
        world.advance(*model,dt,motion,first && a[8]!=0);
        static float time=0;
        time+=std::min(dt,.08f);
        gpu.draw(world,camera(a[0],a[1],a[2],first),w,h,time);
        return nullptr;
    } catch (const std::exception& e) {return env->NewStringUTF(e.what());}
}
#endif
