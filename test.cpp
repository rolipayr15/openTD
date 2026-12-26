// SPDX-License-Identifier: GPL-3.0-only
#include "volume.hpp"
#include <cassert>
#include <stdexcept>
using namespace opentd;

void reject(const Bytes& b) {
    try { Volume::load(b); }
    catch (const std::invalid_argument&) { return; }
    assert(false);
}
int main() {
    Bytes b={'V','O','X',' ',150,0,0,0,'M','A','I','N',0,0,0,0,52,0,0,0,
             'S','I','Z','E',12,0,0,0,0,0,0,0,5,0,0,0,2,0,0,0,2,0,0,0,
             'X','Y','Z','I',16,0,0,0,0,0,0,0,3,0,0,0,
             1,1,1,255, 4,1,1,7, 0,0,0,1};
    auto v=Volume::load(b);
    assert(v.width()==5 && v.height()==2 && v.depth()==2);
    assert(v.firstX(1,1)==1 && v.material(1,1,1)==255);
    assert(v.erase(1,1,1) && !v.erase(1,1,1));
    assert(v.firstX(1,1)==4 && v.firstX(0,0)==0);
    assert(v.erase(4,1,1) && v.firstX(1,1)==-1);
    for (unsigned i=0; i<b.size(); ++i) reject(Bytes(b.begin(),b.begin()+i));
    for (int offset : {4,16,24,33,48,56,60}) {
        auto bad=b;
        bad[offset]=254;
        reject(bad);
    }
    auto rgba=b;
    rgba.insert(rgba.end(),{'R','G','B','A',0,4,0,0,0,0,0,0,12,34,56,255});
    rgba.resize(b.size()+1036);
    rgba[16]=64; rgba[17]=4;
    assert(Volume::load(rgba).color(1)==0xff0c2238);
    b[63]=0;
    reject(b);
}
