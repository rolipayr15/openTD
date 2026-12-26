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
for x in range(28):
    for y in range(39):
        blocks[x,y,0]=4 if (x+y)%5 else 7
for y in (10,28):
    for z in range(1,9):
        blocks[12,y,z]=11
for y in range(5,34):
    for x in range(10,15):
        blocks[x,y,9]=9 if x in (11,12,13) else 6
    for x in (10,14):
        if (y-5)%4==0: blocks[x,y,10]=6
        blocks[x,y,11]=2
for y in (5,33):
    for z in range(12,15): blocks[10,y,z]=6
    blocks[10,y,15]=3
for y in (2,36):
    for x in (5,21):
        for z in range(1,8): blocks[x,y,z]=5
        for z in range(5,11):
            for i in range(-2,3):
                for j in range(-2,3):
                    if i*i+j*j<=10-z: blocks[x+i,y+j,z]=8
for y in (6,31):
    for x in range(19,24):
        for z in range(1,4):
            for j in range(3): blocks[x,y+j,z]=9 if z!=2 else 5
# Low maintenance passage beyond the deck, then a two-cell hurdle.
for x in range(17,22):
    for y in range(16,23):
        blocks[x,y,3]=6 if x not in (17,21) else 10
        if y in (16,22):
            for z in (1,2): blocks[x,y,z]=7
for y in range(17,22):
    for z in (1,2): blocks[25,y,z]=2 if z==2 else 5
cells=[bytes((x,y,z,c)) for (x,y,z),c in blocks.items()]
colors=b''.join(c.to_bytes(3,'big')+bytes([255]) for c in palette+[0xff6a16]).ljust(1024,bytes(1))
size=chunk(b'SIZE',struct.pack('<III',28,39,16))
data=chunk(b'XYZI',struct.pack('<I',len(cells))+b''.join(cells))
with ZipFile('bridge.zip','w',ZIP_DEFLATED) as out:
    out.writestr('bridge.vox',b'VOX '+struct.pack('<I',150)+chunk(b'MAIN',b'',size+data+chunk(b'RGBA',colors)))
    out.writestr('info.txt','name = Виадук\nauthor = openTD\ndescription = Перебей обе оранжевые опоры и проследи за пролётом.')
    out.writestr('main.xml','<scene><vox file="MOD/bridge.vox"/><script file="MOD/main.lua"/></scene>')
    out.writestr('main.lua','''SetBreakColumn(11)
function tick(dt)
    if GetInt("level.landed") >= 100 then
        SetString("level.objective", "Пролёт на земле. Задание выполнено!")
    elseif GetInt("level.falling") >= 100 then
        SetString("level.objective", "Пролёт падает!")
    else
        SetString("level.objective", "Перебей обе оранжевые опоры")
    end
end''')
