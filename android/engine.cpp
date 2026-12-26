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
    Camera c(*model,yaw,pitch,first?1.f:zoom);
    if(first) c.eye=world.player;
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
    if (std::string(luaL_checkstring(L,1))!="level.removed")
        return luaL_error(L,"Unsupported GetInt key");
    lua_pushinteger(L,removed);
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
    if (model->height()>96 || model->depth()>96)
        throw std::runtime_error("Preview limit Y/Z: 96");
    world.spawn(*model);
    world.rebuild(*model);
    removed=0;
    objective="Коснись блока, чтобы убрать его";
    if (code.find(char(27))!=std::string::npos) throw std::runtime_error("Text Lua only");
    vm=lua_newstate(allocate,nullptr);
    if (!vm) throw std::runtime_error("Lua allocation");
    lua_register(vm,"GetInt",getInt);
    lua_register(vm,"SetString",setString);
    // Keep callback keys alive even when a script reaches its memory limit.
    lua_pushliteral(vm,"init");
    lua_pushliteral(vm,"tick");
    check(luaL_loadbuffer(vm,code.data(),code.size(),"@main.lua"));
    lua_sethook(vm,limit,LUA_MASKCOUNT,50000);
    check(lua_pcall(vm,0,0,0));
    call("init");
}
static bool tap(const Camera& camera,float u,float v) {
    auto h=trace(*model,camera.eye,camera.ray(u,v));
    if (!h.id || !model->erase(h.cell[0],h.cell[1],h.cell[2])) return false;
    world.shatter(*model,h);
    world.rebuild(*model);
    ++removed;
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
    for(int i=0;i<200;++i) world.advance(*model,.016f,{1,0,0});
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
    for (auto s:{"while true do end","os.execute('test')","local a={} while true do a={a,a,a,a,a,a,a,a} end","\033Lua"}) {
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
            float a[6];
            env->GetFloatArrayRegion(touch,0,6,a);
            tap(camera(a[0],a[1],a[2],a[5]!=0),a[3],a[4]);
        }
        call("tick",dt);
        if (vox || touch) {
            jint stats[]={model->width(),model->height(),model->depth(),removed};
            env->SetIntArrayRegion(frame,0,4,stats);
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
        float a[8];
        env->GetFloatArrayRegion(input,0,8,a);
        if(a[7]) world.spawn(*model);
        bool first=a[3]!=0;
        V motion{};
        if(first) {
            float c=std::cos(a[0]),s=std::sin(a[0]);
            motion={c*a[4]+s*a[5],s*a[4]-c*a[5],a[6]};
        }
        world.advance(*model,dt,motion);
        static float time=0;
        time+=std::min(dt,.08f);
        gpu.draw(world,camera(a[0],a[1],a[2],first),w,h,time);
        return nullptr;
    } catch (const std::exception& e) {return env->NewStringUTF(e.what());}
}
#endif
