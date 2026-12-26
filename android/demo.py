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

# A tidal freight terminal. Coordinates are relative to the old quay edge.
import math
palette += [0x853c2e,0x9d5037,0x69372b,0x252f35,0x8db6bc,0xffdb94,
            0x996323,0x395249,0x253d35,0x486254,0x394144,0x41494b,
            0x64665d,0xcac1a1,0x485152,0x334040,0x323937,0x7d7866,0x9c6935]
# Primer, asphalt, lane paint, salt marks and rainwater.
for x in range(-32,144):
    for y in range(156):
        box(x,y,0,1,1,4,17)
        c=rng.choices([33,34,37,35],[35,43,17,5])[0]
        if y in (58,59,96,97): c=40
        if y<58 or y>97:
            c=17 if x%10==0 or y%10==0 else rng.choice([35,35,7,40])
        elif math.sin(x*.23+y*.17)+math.cos(y*.68-x*.12)+math.sin(.31*x-.47*y)>.97:
            c=38
        if y in (64,91) or (y in (77,78) and x%18<10):
            if rng.random()>.09: c=14 if x<65 else 36
        if y in (60,95) and x%18<5: c=6 if x%2 else 13
        blocks[x,y,3]=c
for x in (-31,140):
    for y in range(0,156,10): box(x,y,4,2,2,2,6)
for y in (40,112):
    box(46,y-2,4,8,8,2,7)
    box(47,y-1,6,6,6,1,6)
    box(48,y,7,4,4,26,11)
    for z in (8,9,29,30): box(48,y,z,4,4,1,14)
    box(46,y-2,33,8,8,3,17)
    # A bronze bearing carries vertical load while allowing the deck to tip.
    box(48,y,32,4,4,1,41)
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
# Suspended service lights, cross beams and truss.
for y in range(22,134,14):
    box(42,y,34,16,2,2,6)
    for i in range(14):
        box(39,y+i,33+min(i,13-i)//2,1,1,1,13)
for y in (56,98):
    box(45,y,32,8,2,4,26)
    box(45,y,31,8,2,1,3)

def shed(x,y,w,h,top,red):
    # Hollow workshops with pitched tin roofs and open doors facing the road.
    for i in range(w):
        for j in range(h):
            rise=min(j,h-1-j)//3
            if i in (0,w-1) or j in (0,h-1):
                for z in range(4,top+rise):
                    if i==0 and abs(j-h//2)<6 and z<24: continue
                    c=17 if z<8 else (red+int((i+j)%5==0))
                    if z in (10,top-2): c=36
                    if 13<=z<=20 and (i+j)%10 in range(2,9):
                        c=26 if (i+j)%10==5 or z==17 else (28 if (i+j)//10%3 else 27)
                    blocks[x+i,y+j,z]=c
            box(x+i,y+j,top+rise,1,1,2,6 if i%7 else 13)
    for j in range(h):
        box(x-1,y+j,top+min(j,h-1-j)//3,1,1,2,36)
    for j in (1,h-2):
        box(x,y+j,4,2,1,top-4,6)
    box(x-2,y+h//2-7,24,2,15,1,26)
    box(x-2,y+h//2-1,23,1,3,1,3)
    box(x+w//2,y+5,top+1,4,4,15,25)
    box(x+w//2-1,y+4,top+15,6,6,1,26)

shed(7,3,29,30,31,23)
shed(65,108,38,41,37,23)
shed(105,10,31,39,28,17)
# Harbour gantry. Open lattice, counterweight and hanging hook.
for x in (114,124):
    for y in (103,113):
        box(x,y,4,2,2,62,29)
    for z in range(8,63):
        box(x,103+abs((z-8)%20-10),z,1,2,1,14)
box(112,101,63,16,16,4,29)
box(114,104,67,10,11,8,27)
box(113,103,75,12,13,2,6)
for z in (77,83): box(117,46,z,5,87,1,14)
for j in range(46,133):
    for x in (117,121): box(x,j,77+abs((j-46)%12-6),1,2,1,29)
box(115,121,70,9,12,7,17)
box(119,50,48,1,1,29,6)
box(118,49,46,3,3,3,14)
# Conifers, clumps of undergrowth, curb posts and a stack of freight containers.
for x,y,h in [(-5,123,47),(8,138,55),(24,128,40),(19,148,42),(74,15,52),
              (98,20,39),(130,145,52),(132,56,43),(124,87,34),(-6,13,52)]:
    box(x,y,4,2,2,h-4,5)
    for z in range(12,h):
        r=max(1,int((h-z)*.235)-(z%5)//2)
        for i in range(-r,r+1):
            for j in range(-r,r+1):
                if i*i+j*j<=r*r+max(0,rng.randint(-1,2)):
                    blocks[x+i,y+j,z]=rng.choice((30,31,32,32) if z%5>1 else (30,31))
for j in (53,102):
    for x in (-13,0,13,26,68,80,92):
        box(x,j,4,2,2,5,14)
        box(x,j,7,2,2,1,26)
        box(x,j,9,2,2,1,36)
    for _ in range(120):
        x=rng.randint(-27,35)
        box(x,j+rng.randint(-3,3),4,1,1,rng.randint(1,3),rng.choice((8,16,30)))
for x,y,z,c in [(4,121,4,10),(7,121,14,24),(63,25,4,24),(80,25,4,10)]:
    box(x,y,z,16,10,10,c)
    for i in range(0,16,3): box(x+i,y-1,z,1,12,10,c)
    for top in (z,z+9): box(x,y-1,top,16,12,1,26)
    for j in (1,4,7): box(x-1,y+j,z+1,1,1,8,13)

# Low passage and a barrier on the far side.
for y in (64,88):
    box(68,y,4,20,4,10,7)
    for x in (68,86): box(x,y,4,2,4,10,10)
box(68,64,14,20,28,2,10)
for y in range(64,92): box(67,y,14,1,1,2,14 if y%6<3 else 6)
box(100,68,4,3,20,8,20)
for y in range(68,88,4): box(100,y,10,3,2,2,1)
for y in (34,108):
    box(83,y,4,18,14,12,12)
    for z in (4,14): box(83,y,z,18,14,2,5)
    for j in (y,y+12): box(83,j,4,2,2,12,9)
# A second rocky shore, separated from the playable quay by a channel.
# Columns and trees are ordinary model cells, so orbit tools can cut them too.
def hill(x,y):
    return int(10 + 3*math.sin(y*.12)+2*math.cos(x*.31-y*.21) + 4*math.cos(y*.037))
for y in range(13,145):
    for x in range(185,221):
        h=min(hill(x,y),x-185+int(math.sin(y*.13)*5),y-13,144-y,221-x)
        if h<=0: continue
        box(x,y,0,1,1,h,17 if h<4 else 35)
        blocks[x,y,h-1]=rng.choice((16,30,31,32)) if h>4 else 40
for y in range(24,136,5):
    x=rng.randint(199,213)
    base=next((z for z in range(25,-1,-1) if (x,y,z) in blocks),0)
    top=base+rng.randint(14,32)
    box(x,y,base,1,1,top-base,5)
    for z in range(base+6,top):
        r=min(3,(top-z)//5)
        for i in range(-r,r+1):
            for j in range(-r,r+1):
                if i*i+j*j<=r*r: blocks[x+i,y+j,z]=rng.choice((30,31,32))
for x,y,h in ((208,94,58),(215,106,46)):
    box(x,y,0,4,4,h,25)
    for z in range(h-18,h,6): box(x,y,z,4,4,2,36)
    box(x-1,y-1,h,6,6,2,6)
    box(x,y,h+2,1,1,1,28)

# Two inset loading bays and ribbed shutter doors.
for x,y in ((65,119),(105,15)):
    for i in range(8):
        box(x-1,y+i,4,1,1,11,19 if i%2 else 17)
    box(x-2,y,15,2,8,1,6)
# Street fixtures either side of the entrance.
for x,y,direction in ((9,44,1),(24,107,-1)):
    box(x,y,4,2,2,24,26)
    for j in range(8):
        box(x,y+direction*j,27+j//3,2,1,2,13)
    box(x-1,y+direction*7-1,29,4,4,1,6)
    box(x,y+direction*7,28,2,2,1,3)

# Two young trees below the outer beams, separated from the deck by air.
for y in (28,128):
    box(40,y,4,2,2,21,12)
    for z,r in ((20,2),(21,3),(22,3),(23,3),(24,2),(25,2),(26,1),(27,1),(28,0)):
        for i in range(-r,r+1):
            for j in range(-r,r+1):
                if i*i+j*j<=r*r and (40+i,y+j,z) not in blocks:
                    blocks[40+i,y+j,z]=rng.choice((16,30,31,32))

cells=[bytes((x+32,y,z,c)) for (x,y,z),c in blocks.items()]
colors=b''.join(c.to_bytes(3,'big')+bytes([255]) for c in palette).ljust(1024,bytes(1))
size=chunk(b'SIZE',struct.pack('<III',256,156,88))
data=chunk(b'XYZI',struct.pack('<I',len(cells))+b''.join(cells))
with ZipFile('bridge.zip','w',ZIP_DEFLATED) as out:
    out.writestr('bridge.vox',b'VOX '+struct.pack('<I',150)+chunk(b'MAIN',b'',size+data+chunk(b'RGBA',colors)))
    out.writestr('info.txt','name = Виадук\nauthor = openTD\ndescription = Перережь одну опору, посмотри на наклон пролёта и выбей вторую.')
    out.writestr('main.xml','<scene><vox file="MOD/bridge.vox"/><script file="MOD/main.lua"/></scene>')
    out.writestr('main.lua','''SetBearing(41)
SetImpactStrength(12,4)
SetImpactStrength(16,1.8)
SetImpactStrength(30,1.8)
SetImpactStrength(31,1.8)
SetImpactStrength(32,1.8)
SetGridScale(4)
SetPlayerSize(1.5)
SetStart(10,78,4)
SetFinish(6,1)
SetFinish(10,1)
SetFinish(11,1)
SetFinish(13,1)
SetFinish(19,1)
SetFinish(26,1)
SetFinish(29,1)
SetFinish(38,2)
SetFinish(27,3)
SetFinish(28,4)
function tick(dt)
    if GetInt("level.bearings") > 16 then
        SetString("level.objective", "Буром прорежь оранжевую опору по ширине")
    elseif GetInt("level.bearings") > 0 then
        SetString("level.objective", "Пролёт потерял опору. Выбей вторую!")
    elseif GetInt("level.falling") >= 3000 then
        SetString("level.objective", "Пролёт падает!")
    elseif GetInt("level.landed") >= 3000 then
        SetString("level.objective", "Пролёт обрушен. Задание выполнено!")
    else
        SetString("level.objective", "Расчисти обломки под пролётом")
    end
end''')
