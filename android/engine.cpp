#include <cstring>
// SPDX-License-Identifier: GPL-3.0-only
#include "editor.hpp"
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
static std::unique_ptr<Draft> draft;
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
struct HudState {
    int accent=0x73ebc2;
    bool aim=true,goal=true;
    std::string label;
};
static HudState hud;
static int uiAccent(lua_State* L){
    int rgb=0;
    for(int i=1;i<=3;i++){
        double n=luaL_checknumber(L,i);
        if(!(n>=0 && n<=1))return luaL_error(L,"UiSetAccent expects 0..1");
        rgb=(rgb<<8)|int(n*255+.5);
    }
    hud.accent=rgb;
    return 0;
}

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
    else if(!strcmp(key,"level.broken")) lua_pushinteger(L,world.support.broken);
    else if(!strcmp(key,"level.falling")) lua_pushinteger(L,world.support.active());
    else if(!strcmp(key,"level.bearings")) lua_pushinteger(L,world.support.supportedPads);
    else if(!strcmp(key,"level.bodies")) lua_pushinteger(L,world.support.bodies.size()-1);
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
static int contexts[9],ctxCount;
static double elapsed;
static int parameter(lua_State* L) {
    auto field=static_cast<float*>(lua_touserdata(L,lua_upvalueindex(1)));
    int index=lua_tointeger(L,lua_upvalueindex(2));
    if(index){
        double n=luaL_checknumber(L,index);
        if(!(n>=lua_tonumber(L,lua_upvalueindex(3)) && n<=lua_tonumber(L,lua_upvalueindex(4))))
            return luaL_error(L,"Parameter outside allowed range");
        *field=n;
        return 0;
    }
    lua_pushnumber(L,*field);
    return 1;
}
static void bindParam(const char* get,const char* set,float& value,float lo,float hi){
    for(int i=0;i<2;++i){
        lua_pushlightuserdata(vm,&value);
        lua_pushinteger(vm,i);
        lua_pushnumber(vm,lo);
        lua_pushnumber(vm,hi);
        lua_pushcclosure(vm,parameter,4);
        lua_setglobal(vm,i?set:get);
    }
}
static void call(const char* name, double dt=-1) {
    if(dt>=0)elapsed+=dt;
    for(int i=0;i<ctxCount;i++){
        lua_sethook(vm,limit,LUA_MASKCOUNT,50000);
        lua_rawgeti(vm,LUA_REGISTRYINDEX,contexts[i]);
        lua_getfield(vm,-1,name);
        lua_remove(vm,-2);
        if(lua_isnil(vm,-1)){lua_pop(vm,1);continue;}
        if(dt>=0)lua_pushnumber(vm,dt);
        check(lua_pcall(vm,dt>=0,0,0));
    }
}
static void stop() {
    draft.reset();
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
    lua_register(vm,"SetImpactStrength",[](lua_State* L){
        double id=luaL_checknumber(L,1);
        double value=luaL_checknumber(L,2);
        if(world.revision || !(id>=1 && id<=255 && id==int(id) && value>=.5 && value<=100))
            return luaL_error(L,"SetImpactStrength expects material 1..255 and strength 0.5..100 on load");
        world.support.strength[int(id)]=value;
        return 0;
    });
    lua_register(vm,"SetBearing",[](lua_State* L){
        double id=luaL_checknumber(L,1);
        if(world.revision || !(id>=1 && id<=255 && id==int(id)))
            return luaL_error(L,"Invalid bearing material");
        world.support.bearing=int(id);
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
    hud=HudState{};
    lua_register(vm,"UiSetAccent",uiAccent);
    lua_register(vm,"UiShowCrosshair",[](lua_State* L){
        luaL_checktype(L,1,LUA_TBOOLEAN);hud.aim=lua_toboolean(L,1);return 0;
    });
    lua_register(vm,"UiShowObjective",[](lua_State* L){
        luaL_checktype(L,1,LUA_TBOOLEAN);hud.goal=lua_toboolean(L,1);return 0;
    });
    lua_register(vm,"UiSetLabel",[](lua_State* L){
        size_t length=0;
        const char* text=luaL_checklstring(L,1,&length);
        if(length>256)return luaL_error(L,"UiSetLabel limit 256 bytes");
        hud.label.assign(text,length);return 0;
    });
    lua_register(vm,"GetInt",getInt);
    lua_register(vm,"SetString",setString);
    // Keep callback keys alive even when a script reaches its memory limit.
    lua_pushliteral(vm,"init");
    lua_pushliteral(vm,"tick");
    elapsed=0;
    lua_register(vm,"GetTime",[](lua_State* L){lua_pushnumber(L,elapsed);return 1;});
    bindParam("GetGravityScale","SetGravityScale",world.gravity,.25,2);
    bindParam("GetJumpSpeed","SetJumpSpeed",world.jumpSpeed,1,24);
    bindParam("GetWalkSpeed","SetWalkSpeed",world.walkSpeed,1,16);
    bindParam("GetSunScale","SetSunScale",world.sun,0,3);
    bindParam("GetAmbientScale","SetAmbientScale",world.ambient,0,3);
    bindParam("GetFogScale","SetFogScale",world.fog,0,6);
    bindParam("GetSaturation","SetSaturation",world.saturation,0,2);
    ctxCount=1;
    for(char c:code)if(!c && ++ctxCount>9)throw std::runtime_error("Too many scripts");
    for(int i=0;i<ctxCount;++i){
        lua_newtable(vm);
        lua_newtable(vm);
        lua_pushvalue(vm,LUA_GLOBALSINDEX);
        lua_setfield(vm,-2,"__index");
        lua_setmetatable(vm,-2);
        contexts[i]=luaL_ref(vm,LUA_REGISTRYINDEX);
    }
    size_t from=0;
    for(int i=0;i<ctxCount;++i){
        size_t end=code.find(char(0),from);
        if(end==std::string::npos)end=code.size();
        std::string file=i?"@addon"+std::to_string(i)+".lua":"@main.lua";
        check(luaL_loadbuffer(vm,code.data()+from,end-from,file.c_str()));
        lua_rawgeti(vm,LUA_REGISTRYINDEX,contexts[i]);
        lua_setfenv(vm,-2);
        lua_sethook(vm,limit,LUA_MASKCOUNT,50000);
        check(lua_pcall(vm,0,0,0));
        from=end+1;
    }
    call("init");
    if(world.support.bearing)world.support.scan(*model,world.finish);
    world.spawn(*model);
    if(world.customStart && world.body(*model,world.feet,false)) throw std::runtime_error("Spawn blocked");
    world.rebuild(*model);
}
static bool tap(const Camera& camera,float u,float v,int tool=0,bool first=false) {
    auto ray=camera.ray(u,v);
    auto h=world.support.ray(*model,camera.eye,ray);
    float length=std::sqrt(ray.x*ray.x+ray.y*ray.y+ray.z*ray.z);
    if(!h.id || (first && h.t*length>world.scale*(tool==1?32.f:tool==2?7.f:13.f))) return false;
    int target=world.support.owner(*model,h);
    auto strike=[&](Hit hit){
        if(world.support.owner(*model,hit)!=target)return;
        if(!hit.id || !model->erase(hit.cell[0],hit.cell[1],hit.cell[2])) return;
        world.shatter(*model,hit);
        ++removed;
        if(hit.id==world.fragileColumn) for(int step:{-1,1}) {
            Hit part=hit;
            int x=part.cell[0],y=part.cell[1];
            for(int z=part.cell[2]+step;World::solid(*model,x,y,z) && model->material(x,y,z)==part.id && world.support.owner((z*model->height()+y)*model->width()+x)==target;z+=step) {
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
            Hit next=world.support.ray(*model,camera.eye,ray);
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
    world.damagePending=false;
    world.support.scan(*model,world.finish,camera.eye+ray*h.t,ray*(1/length),
        tool==2?8500.f:tool==1?2800.f:900.f);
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
    assert(world.player.x>0 && world.player.x<6 && !world.blocked(*model,world.player,.35f));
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
    {
        auto initial=model->dense();
        Draft paint(*model,world);
        auto c=paint.view(0,1.56f,2,0,0);
        int color=paint.brush(c,0,0,3,1,0);
        assert(color>0);
        int alt=color==1?2:1;
        assert(paint.brush(c,0,0,1,alt,0)==1);
        assert(paint.brush(c,0,0,3,1,0)==alt);
        assert(paint.history(false) && paint.grid.dense()==initial);
        assert(paint.history(true));
        assert(paint.brush(c,0,0,2,1,1)>0);
        assert(paint.brush(c,0,0,0,alt,1)>0);
        auto saved=Volume::load(paint.encode(world));
        assert(saved.dense()==paint.grid.dense() && model->dense()==initial);
        for(int i=1;i<=255;i++)assert(saved.color(i)==paint.grid.color(i));
    }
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
    for(int i=0;i<120;i++) world.advance(*model,1.f/60,{});
    assert(!world.support.active() && !world.support.broken);
    {
        Draft paint(*model,world);
        auto check=Volume::load(paint.encode(world));
        assert(check.dense()==paint.grid.dense());
    }
    for(float y:{41.5f,113.5f}) {
        auto aimPoint=V{80.1f,y,16.5f};
        assert(trace(*model,aim.eye,aimPoint+aim.eye*(-1)).id==11);
    }
    auto canopy=[&](int y){
        int n=0;
        for(int i=-3;i<=3;i++)for(int j=-3;j<=3;j++)for(int z=20;z<=28;z++)
            n+=model->material(72+i,y+j,z)!=0;
        return n;
    };
    int left=canopy(28),right=canopy(128);
    for(float y:{40.5f,112.5f}) {
        aim.eye={10,y+1,16.5f};
        assert(!tap(aim,0,0,0,true));
        assert(tap(aim,0,0,1,true));
        assert(model->material(80,int(y)+3,16));
        assert(world.pieces.back().bounce>.4f);

        aim.eye.y=y+3;
        assert(tap(aim,0,0,1,true));
        if(y<60) {
            for(int i=0;i<60;i++) world.advance(*model,1.f/60,{});
            assert(world.support.supportedPads==16);
            call("tick",.1);
            assert(objective.find("вторую")!=std::string::npos);
            const auto& span=world.support.bodies.back();
            assert(span.count>3000 && std::abs(span.axes.z.y)>.01f);
        }
    }
    assert(world.support.active()>3000 && world.support.supportedPads==0);
    call("tick",.1);
    assert(objective.find("падает")!=std::string::npos);
    for(int i=0;i<600 && world.support.active();i++) world.advance(*model,1.f/60,{});
    call("tick",.1);
    for(const auto& b:world.support.bodies) {
        assert(std::abs(norm(b.axes.x)-1)<.001f);
        assert(std::abs(dot(b.axes.x,b.axes.y))<.001f);
        for(V p:b.skin) assert(b.point(p).z>-.5f);
    }
    assert(!world.support.active() && world.support.peakSpin>.01f);
    assert(world.support.bodies.back().position.z<34);
    assert(world.support.broken>0 && world.support.fractured<world.support.broken);
    fprintf(stderr,"crowns %d -> %d, %d -> %d\n",left,canopy(28),right,canopy(128));
    assert(canopy(28)+canopy(128)<left+right);
    assert(model->material(72,28,0) && model->material(72,128,0));
    assert(world.support.landed>3000);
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
    const auto& deck=world.support.bodies.back();
    aim.eye=deck.point({61,78,36.5f});
    aim.forward=deck.axes.x;
    Hit rotated=world.support.ray(*model,aim.eye,aim.forward);
    assert(rotated.id && world.support.owner(*model,rotated)>0);
    int before=removed;
    assert(tap(aim,0,0,2,true) && removed>before+1);
    start(vox,std::string("x=3 function tick(dt) SetSunScale(x) end")+char(0)+
        "x=2 function init() SetWalkSpeed(11) end function tick(dt) SetGravityScale(x) end");
    call("tick",.1);
    assert(world.walkSpeed==11 && world.sun==3 && world.gravity==2);
    start(vox,"function tick(dt) UiSetAccent(1,.5,0) UiShowCrosshair(false) UiShowObjective(false) UiSetLabel('test') end");
    call("tick",.1);
    assert(hud.accent==0xff8000 && !hud.aim && !hud.goal && hud.label=="test");
    start(vox,"");
    assert(hud.aim && hud.goal && hud.label.empty());
    for (auto s:{"UiSetAccent(0/0,0,1)","UiShowObjective(0)","SetImpactStrength(1,-1)","SetImpactStrength(300,1)","SetFogScale(0/0)","SetGravityScale(0)","SetFinish(1,9)","SetStart(-1,0,0)","while true do end","os.execute('test')","local a={} while true do a={a,a,a,a,a,a,a,a} end","\033Lua"}) {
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
        jint stats[]={model->width(),model->height(),model->depth(),removed,int(world.surface.size()),
            world.support.active(),int(world.support.bodies.size())-1,world.support.impacts,
            int(world.support.peakSpin*1000),world.support.discarded,world.support.broken,world.support.fractured,
            hud.accent,int(hud.aim),int(hud.goal),int(objective.size())};
        env->SetIntArrayRegion(frame,0,16,stats);
        return output(env,objective+hud.label);
    } catch (const std::exception& e) {
        stop();
        return output(env,std::string(1,'\0')+e.what());
    }
}
extern "C" JNIEXPORT jint JNICALL Java_org_opentd_beta_Home_paint(
    JNIEnv* env,jobject,jint mode,jint id,jint radius,jfloatArray pose,jintArray colors){
    std::lock_guard<std::mutex> lock(guard);
    try{
        if(!model)return -1;
        if(mode==6){
            if(!draft)draft=std::make_unique<Draft>(*model,world);
            jint palette[256]{};
            bool used[256]{};
            for(auto id:draft->grid.dense())used[id]=true;
            bool black=false;
            for(int i=1;i<=255;i++){
                unsigned color=draft->grid.color(i);
                if((color&0xffffff)==0){
                    if(black && !used[i])continue;
                    black=true;
                }
                palette[i]=jint(color|0xff000000u);
            }
            env->SetIntArrayRegion(colors,0,256,palette);
            return 1;
        }
        if(!draft)return -1;
        if(mode==4 || mode==5)return draft->history(mode==5);
        float a[7];env->GetFloatArrayRegion(pose,0,7,a);
        return draft->brush(draft->view(a[0],a[1],a[2],a[3],a[4]),a[5],a[6],mode,id,radius);
    }catch(const std::exception&){return -1;}
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_org_opentd_beta_Home_exportMap(JNIEnv* env,jobject){
    std::lock_guard<std::mutex> lock(guard);
    try{
        if(!draft)throw std::runtime_error("No draft");
        auto data=draft->encode(world);
        auto bytes=env->NewByteArray(data.size());
        if(bytes)env->SetByteArrayRegion(bytes,0,data.size(),reinterpret_cast<const jbyte*>(data.data()));
        return bytes;
    }catch(const std::exception& e){
        env->ThrowNew(env->FindClass("java/io/IOException"),e.what());
        return nullptr;
    }
}
extern "C" JNIEXPORT jstring JNICALL Java_org_opentd_beta_Home_render(
    JNIEnv* env,jobject,jint w,jint h,jfloatArray input,jfloat dt,jboolean init) {
    std::lock_guard<std::mutex> lock(guard);
    try {
        if(init) { gpu.init(); return nullptr; }
        if(!model || !w || !h) return nullptr;
        float a[22];
        env->GetFloatArrayRegion(input,0,22,a);
        static thread_local bool wasEditor=false;
        bool edit=a[19]==2 && draft;
        if(wasEditor!=edit){gpu.uploaded=0;gpu.lastDay=-1;wasEditor=edit;}
        if(edit){
            auto& view=draft->preview;
            view.shadows=a[17]!=0;view.enhanced=a[13]!=0;
            gpu.draw(view,draft->view(a[0],a[1],a[2],a[20],a[21]),w,h,0);
            return nullptr;
        }
        world.shadows=a[17]!=0;
        world.debris=a[18]!=0;
        world.userSun=a[14];world.userFog=a[15];world.userGravity=a[16];
        if(!a[19] && a[7]) world.spawn(*model);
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
        if(!a[19])world.advance(*model,dt,motion,first && a[8]!=0);
        static float time=0;
        if(!a[19])time+=std::min(dt,.08f);
        gpu.draw(world,camera(a[0],a[1],a[2],first),w,h,time);
        return nullptr;
    } catch (const std::exception& e) {return env->NewStringUTF(e.what());}
}
#endif
