# SPDX-License-Identifier: GPL-3.0-only
import struct
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

def chunk(tag, body, children=b''):
    return tag + struct.pack('<II', len(body), len(children)) + body + children

cells = []
for z in range(24):
    radius = 10 if z < 2 else 6 - z // 5 if z < 17 else [6, 4, 4, 4, 6, 4, 2][z-17]
    for y in range(-radius, radius+1):
        for x in range(-radius, radius+1):
            if x*x+y*y > radius*radius:
                continue
            color = 4 if z<2 else 3 if 18<=z<=20 else 2 if z>=17 or z//4%2 else 1
            if x < 0 and 2 <= z < 17 and (z+y)%4 != 0:
                color = 5
            cells.append(bytes((x+10,y+10,z,color)))
size = chunk(b'SIZE', struct.pack('<III',21,21,24))
data = chunk(b'XYZI', struct.pack('<I',len(cells))+b''.join(cells))
with ZipFile('beacon.zip','w',ZIP_DEFLATED) as out:
    out.writestr('beacon.vox', b'VOX '+struct.pack('<I',150)+chunk(b'MAIN',b'',size+data))
    for f in Path('demo').iterdir():
        out.write(f,f.name)
