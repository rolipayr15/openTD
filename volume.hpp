// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <cstdint>
#include <vector>
#include <array>

namespace opentd {
using Bytes = std::vector<std::uint8_t>;

class Volume {
public:
    static Volume load(const Bytes& vox);
    int width() const { return w; }
    int height() const { return h; }
    int depth() const { return d; }
    std::uint32_t color(std::uint8_t id) const { return palette[id]; }
    const Bytes& dense() const { return cells; }
    int material(int x, int y, int z) const;
    bool place(int x,int y,int z,std::uint8_t id);
    bool erase(int x, int y, int z);
    // Search along +X from the left face. Return -1 for an empty row.
    int firstX(int y, int z) const;

private:
    Volume(int x, int y, int z);
    int index(int x, int y, int z) const;
    int block(int x, int y, int z) const;
    int w, h, d;
    std::array<std::uint32_t,256> palette{0,0xfff6e8cd,0xffeb5038,0xffffcd4b,0xff4b6374,0xff7dd9e7};
    Bytes cells, masks;
};
}
