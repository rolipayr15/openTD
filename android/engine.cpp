// SPDX-License-Identifier: GPL-3.0-only
#include "../volume.hpp"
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
}
static void start(const Bytes& vox,const std::string& code) {
    stop();
    model=std::make_unique<Volume>(Volume::load(vox));
    if (model->height()>96 || model->depth()>96)
        throw std::runtime_error("Preview limit Y/Z: 96");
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
static void tap(int y,int z) {
    int x=model->firstX(y,z);
    if (x>=0 && model->erase(x,y,z)) ++removed;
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
    for (int i=0;i<12;i++) {tap(10,i+2); call("tick",0.1);}
    assert(removed==12 && objective.find("выполнено")!=std::string::npos);
    for (auto s:{"while true do end","os.execute('test')","local a={} while true do a={a,a,a,a,a,a,a,a} end","\033Lua"}) {
        try {start(vox,s); assert(false);} catch(const std::runtime_error&) {}
    }
    stop();
    assert(!used);
}
#else
#include <jni.h>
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
    JNIEnv* env,jobject,jbyteArray vox,jbyteArray code,jintArray frame,jint y,jint z,jdouble dt) {
    try {
        if (!frame) {stop(); return nullptr;}
        if (vox) {
            auto script=bytes(env,code);
            start(bytes(env,vox),std::string(script.begin(),script.end()));
        }
        if (!model || !vm) throw std::runtime_error("No scene");
        if (y>=0) tap(y,z);
        call("tick",dt);
        if (vox || y>=0) {
            int w=model->height(),h=model->depth();
            std::vector<jint> pixels(3+w*h);
            pixels[0]=w; pixels[1]=h; pixels[2]=removed;
            for(int j=0;j<h;++j) for(int i=0;i<w;++i) {
                int x=model->firstX(i,j);
                if(x>=0) pixels[3+j*w+i]=model->material(x,i,j)+256*x;
            }
            env->SetIntArrayRegion(frame,0,pixels.size(),pixels.data());
        }
        return output(env,objective);
    } catch (const std::exception& e) {
        stop();
        return output(env,std::string(1,'\0')+e.what());
    }
}
#endif
