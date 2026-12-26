// SPDX-License-Identifier: GPL-3.0-only
#include "volume.hpp"
#include <stdexcept>
#include <string>

namespace opentd {
namespace {
void require(bool valid) {
    if (!valid) throw std::invalid_argument("Invalid or unsupported VOX 150 model");
}
unsigned bit(int x, int y, int z) {
    return 1u << ((x & 1) + 2*(y & 1) + 4*(z & 1));
}
}
Volume::Volume(int x, int y, int z)
    : w(x), h(y), d(z), cells(w*h*d),
      masks(((w+1)/2)*((h+1)/2)*((d+1)/2)) {}

int Volume::index(int x, int y, int z) const {
    if (x<0 || x>=w || y<0 || y>=h || z<0 || z>=d)
        throw std::out_of_range("Voxel outside model");
    return (z*h+y)*w+x;
}
int Volume::block(int x, int y, int z) const {
    return (z/2*((h+1)/2)+y/2)*((w+1)/2)+x/2;
}
int Volume::material(int x, int y, int z) const {
    return cells[index(x,y,z)];
}
bool Volume::place(int x,int y,int z,std::uint8_t id) {
    auto& cell=cells[index(x,y,z)];
    if (!id || cell) return false;
    cell=id;
    masks[block(x,y,z)] |= bit(x,y,z);
    return true;
}
bool Volume::erase(int x, int y, int z) {
    auto& cell = cells[index(x,y,z)];
    if (!cell) return false;
    cell = 0;
    masks[block(x,y,z)] &= ~bit(x,y,z);
    return true;
}
int Volume::firstX(int y, int z) const {
    index(0,y,z);
    for (int x=0; x<w; x+=2) {
        const auto mask = masks[block(x,y,z)];
        if (mask & bit(x,y,z)) return x;
        if (mask & bit(x+1,y,z)) return x+1;
    }
    return -1;
}

Volume Volume::load(const Bytes& b) {
    require(b.size()>=20 && b.size()<=80u*1024*1024);
    auto word = [&](std::size_t p) {
        require(p<=b.size()-4);
        std::uint32_t n=0;
        for (int i=0; i<4; ++i) n |= std::uint32_t(b[p+i]) << (8*i);
        return n;
    };
    auto tag = [&](std::size_t p) {
        return std::string(b.begin()+p,b.begin()+p+4);
    };
    require(tag(0)=="VOX " && word(4)==150 && tag(8)=="MAIN");
    require(word(12)==0 && word(16)==b.size()-20);
    std::uint32_t x=0,y=0,z=0,count=0;
    std::size_t data=0,rgba=0;
    for (std::size_t p=20; p<b.size();) {
        require(b.size()-p>=12);
        const auto name=tag(p);
        const auto len=word(p+4);
        require(word(p+8)==0);
        p+=12;
        require(len<=b.size()-p);
        if (name=="SIZE") {
            require(!x && len==12);
            x=word(p); y=word(p+4); z=word(p+8);
            require(x && y && z && x<=256 && y<=256 && z<=256);
        } else if (name=="XYZI") {
            require(x && !data && len>=4);
            count=word(p);
            require(count<=x*y*z && len==4+4*count);
            data=p+4;
        } else if (name=="RGBA") {
            require(!rgba && len==1024); rgba=p;
        } else if (name=="PACK") {
            require(len==4 && word(p)==1);
        } else {
            require(false);
        }
        p+=len;
    }
    require(data!=0);
    Volume result(x,y,z);
    if (rgba) for (int i=1;i<=255;++i,rgba+=4)
        result.palette[i]=0xff000000u | (b[rgba]<<16) | (b[rgba+1]<<8) | b[rgba+2];
    for (unsigned i=0; i<count; ++i,data+=4) {
        const auto a=b[data], c=b[data+1], e=b[data+2], m=b[data+3];
        require(a<x && c<y && e<z && m);
        auto& cell=result.cells[result.index(a,c,e)];
        require(!cell);
        cell=m;
        result.masks[result.block(a,c,e)] |= bit(a,c,e);
    }
    return result;
}
}
