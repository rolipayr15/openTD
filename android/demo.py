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

# A freestanding service bridge. Only the two orange posts carry the span.
blocks.clear()
# Four cells per world unit. All details below are destructible geometry.
import random
rng=random.Random(137)
palette += [0xff771a,0x966449,0x849ca4,0xe6b349,0x38584a,0x537448,
            0x445363,0x506273,0x304350,0xaf4731,0xabb3b0,0x658692]
def box(x,y,z,w,h,d,c):
    for i in range(x,x+w):
        for j in range(y,y+h):
            for k in range(z,z+d):
                blocks[i,j,k]=c

box(0,0,0,112,156,3,17)
for x in range(112):
    for y in range(156):
        c = 18 if (x//9+y//12)%2 else 4
        if rng.random()<.14: c=17
        if y in (67,88) or (y==78 and x%12<6): c=14 if x<65 else 1
        if x==0: c=6 if y%8<4 else 14
        blocks[x,y,3]=c
for y in (40,112):
    box(46,y-2,4,8,8,2,7)
    box(47,y-1,6,6,6,1,6)
    box(48,y,7,4,4,26,11)
    for z in (8,9,29,30): box(48,y,z,4,4,1,14)
    box(46,y-2,33,8,8,3,17)
    for k in range(9):
        for j in (-1,1):
            box(49,y+1+j*k,25+k,2,2,1,11)
box(40,20,36,20,116,2,17)
for y in range(20,136):
    box(41,y,38,18,1,1,rng.choice((9,9,12)))
for x in (40,58):
    box(x,20,33,2,116,3,19)
    box(x,20,36,2,116,1,13)
    box(x,20,38,2,116,1,6)
    for y in range(20,136,6):
        box(x,y,33,2,1,3,13)
        box(x,y,39,1,1,5,20)
    for z in (41,44): box(x,20,z,1,116,1,2)
    for y in range(20,136,12): box(x,y,44,1,2,1,1)
for y in (20,134):
    box(40,y,39,2,2,17,6)
    box(39,y-1,55,4,4,1,17)
    box(39,y-1,56,4,4,3,3)
    box(39,y-1,59,4,4,1,6)
for y in (8,25,130,146):
    for x in (18,86):
        box(x,y,4,3,3,24,5)
        for k in range(20):
            radius=min(8,3+(19-k)//2)
            for i in range(-radius,radius+1):
                for j in range(-radius,radius+1):
                    if i*i+j*j<=radius*radius and rng.random()>.06:
                        blocks[x+i+1,y+j+1,19+k]=rng.choice((15,16,16,8))
# Low passage and a barrier on the far side.
for y in (64,88):
    box(68,y,4,20,4,8,7)
    for x in (68,86): box(x,y,4,2,4,8,10)
box(68,64,12,20,28,2,10)
for y in range(64,92): box(67,y,12,1,1,2,14 if y%6<3 else 6)
box(100,68,4,3,20,8,20)
for y in range(68,88,4): box(100,y,10,3,2,2,1)
for y in (34,108):
    box(83,y,4,18,14,12,12)
    for z in (4,14): box(83,y,z,18,14,2,5)
    for j in (y,y+12): box(83,j,4,2,2,12,9)
cells=[bytes((x,y,z,c)) for (x,y,z),c in blocks.items()]
colors=b''.join(c.to_bytes(3,'big')+bytes([255]) for c in palette).ljust(1024,bytes(1))
size=chunk(b'SIZE',struct.pack('<III',112,156,64))
data=chunk(b'XYZI',struct.pack('<I',len(cells))+b''.join(cells))
with ZipFile('bridge.zip','w',ZIP_DEFLATED) as out:
    out.writestr('bridge.vox',b'VOX '+struct.pack('<I',150)+chunk(b'MAIN',b'',size+data+chunk(b'RGBA',colors)))
    out.writestr('info.txt','name = Виадук\nauthor = openTD\ndescription = Буром прорежь обе оранжевые опоры насквозь и проследи за пролётом.')
    out.writestr('main.xml','<scene><vox file="MOD/bridge.vox"/><script file="MOD/main.lua"/></scene>')
    out.writestr('main.lua','''SetGridScale(4)
function tick(dt)
    if GetInt("level.landed") >= 3000 then
        SetString("level.objective", "Пролёт на земле. Задание выполнено!")
    elseif GetInt("level.falling") >= 3000 then
        SetString("level.objective", "Пролёт падает!")
    else
        SetString("level.objective", "Буром прорежь обе оранжевые опоры насквозь")
    end
end''')
