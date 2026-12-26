// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <cstdint>
#include <vector>

namespace opentd {
using Bytes = std::vector<std::uint8_t>;

class Volume {
public:
    static Volume load(const Bytes& vox);
    int width() const { return w; }
    int height() const { return h; }
    int depth() const { return d; }
    int material(int x, int y, int z) const;
    bool erase(int x, int y, int z);
    // Search along +X from the left face. Return -1 for an empty row.
    int firstX(int y, int z) const;

private:
    Volume(int x, int y, int z);
    int index(int x, int y, int z) const;
    int block(int x, int y, int z) const;
    int w, h, d;
    Bytes cells, masks;
};
}
