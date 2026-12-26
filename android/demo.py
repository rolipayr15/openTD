# SPDX-License-Identifier: GPL-3.0-only
import struct
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

def chunk(tag, body, children=b''):
    return tag + struct.pack('<II', len(body), len(children)) + body + children

blocks = {}
palette=[0xefe9d8,0xda4836,0xffcd4b,0x596071,0x76422a,0x283241,0x87908a,0x7d9455,0xc79962,0x395769]

for z in range(24):
    radius = 10 if z < 2 else 6 - z // 5 if z < 17 else [6, 4, 4, 4, 6, 4, 2][z-17]
    for y in range(-radius, radius+1):
        for x in range(-radius, radius+1):
            if x*x+y*y > radius*radius:
                continue
            color = 4 if z<2 else 3 if 18<=z<=20 else 2 if z>=17 or z//4%2 else 1
            if z==1: color=7 if (x+y)%3 else 4
            if z==1 and x*x+y*y<78: color=8
            if z in (17,21): color=6
            if z in (18,19,20) and (abs(x)==3 and abs(y)==2 or abs(x)==2 and abs(y)==3): color=6
            if z in (8,9,13,14) and (abs(y)<=1 or abs(x)<=1): color=10
            if z in range(2,7) and x<0 and abs(y)<=1: color=5
            blocks[x,y,z]=color
for x in range(-10,-5):
    for y in range(-2,3): blocks[x,y,2]=9
    if x%2==0:
        for y in (-2,2): blocks[x,y,3]=5
for x,y in [(6,4),(5,6),(-4,-7),(4,-6)]:
    for z in range(2,6): blocks[x,y,z]=5
    for z in range(4,9):
        for dx in range(-1,2):
            for dy in range(-1,2):
                if abs(dx)+abs(dy)<=(8-z)//2: blocks[x+dx,y+dy,z]=8
for x,y in [(0,9),(3,8),(-4,7),(8,-3),(7,-5)]:
    for i in range(-1,2):
        for j in range(-1,2):
            blocks[x+i,y+j,2]=7 if i==0 else 4
    blocks[x,y,3]=4
cells=[bytes((x+10,y+10,z,c)) for (x,y,z),c in blocks.items()]
colors=b''.join(c.to_bytes(3,'big')+bytes([255]) for c in palette).ljust(1024,bytes(1))
size = chunk(b'SIZE', struct.pack('<III',21,21,24))
data = chunk(b'XYZI', struct.pack('<I',len(cells))+b''.join(cells))
with ZipFile('beacon.zip','w',ZIP_DEFLATED) as out:
    out.writestr('beacon.vox', b'VOX '+struct.pack('<I',150)+chunk(b'MAIN',b'',size+data+chunk(b'RGBA',colors)))
    for f in Path('demo').iterdir():
        out.write(f,f.name)
