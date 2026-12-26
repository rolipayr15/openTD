-- SPDX-License-Identifier: GPL-3.0-only
-- Single-player global mod. No changes to player, level or environment.
local key = "savegame.mod.opentdprobe"
local recording, visible, page = false, false, 1
local pages, motion, sky, jumps, stats
local fmt = string.format

local function number(v)
    return type(v)=="number" and fmt("%.3f",v) or "-"
end

local function read(fn, name)
    if not fn then return "-" end
    local ok,a,b,c
    if pcall then
        ok,a,b,c=pcall(fn,name)
    elseif name=="jumpSpeed" or name=="friction" or name=="walkingSpeed" or
           name=="fogcolor" or name=="rain" or name=="saturation" then
        ok=true
        a,b,c=fn(name)
    end
    if not ok then return "-" end
    if type(a)=="table" then a,b,c=a[1],a[2],a[3] end
    if type(c)=="number" then return number(a).."/"..number(b).."/"..number(c) end
    return number(a)
end

local function environment(t)
    local env=GetEnvironmentProperty
    sky[#sky+1]=fmt("%.1fs  sun %s  dir %s  sky %s  fog %s  rain %s  sat %s",t,
        read(env,"sunbrightness"),read(env,"sundir"),read(env,"skyboxbrightness"),
        read(env,"fogcolor"),read(env,"rain"),read(GetPostProcessingProperty,"saturation"))
end

function init()
    pages={}
    for i=1,math.min(80,GetInt(key.."count")) do pages[i]=GetString(key.."p"..i) end
end

local function start()
    recording,visible=true,false
    motion,sky,jumps={},{},{}
    stats={t=0,steps=0,walk=0,duck=0,low=999,high=-999,cmax=0,
        params="Player params    jumpSpeed "..read(GetPlayerParam,"jumpSpeed")..
            "    walkingSpeed "..read(GetPlayerParam,"walkingSpeed")..
            "    friction "..read(GetPlayerParam,"friction")}
    environment(0)
end

local function paginate(title,rows)
    for i=1,#rows,15 do
        pages[#pages+1]=title.."\n"..table.concat(rows,"\n",i,math.min(i+14,#rows))
    end
end

local function finish()
    recording,visible,page=false,true,1
    local s=stats
    if s.steps==0 then return end
    environment(s.t)
    local report={
        fmt("Run %.3f s    %d updates    completed jumps %d",s.t,s.steps,#jumps),
        s.params,
        fmt("Ground peak speed    standing %.3f    crouching %.3f",s.walk,s.duck),
        s.onGround and fmt("Camera above feet    min %.3f    max %.3f    peak crouch %.3f",s.low,s.high,s.cmax) or "No ground contact",
        "First environment sample",sky[1],"Last environment sample",sky[#sky],
        "Jumps    start / airtime / time to peak / rise / initial vertical speed"
    }
    for i=1,math.min(5,#jumps) do report[#report+1]=jumps[i] end
    pages={table.concat(report,"\n")}
    paginate("Jump   start / airtime / time to peak / rise / initial vertical speed",jumps)
    paginate("Environment    simulation seconds",sky)
    paginate("Time   |   relative Y   |   vertical speed   |   horizontal speed   |   eye height   |   crouch   |   ground / jump",motion)
    for i,v in ipairs(pages) do SetString(key.."p"..i,v) end
    for i=#pages+1,math.min(80,GetInt(key.."count")) do ClearKey(key.."p"..i) end
    SetInt(key.."count",#pages)
end

function tick()
    if InputPressed("k") then
        if recording then finish() else start() end
    elseif not recording then
        if InputPressed("l") then visible=not visible end
        if visible then
            if InputPressed("pgdown") then page=math.min(#pages,page+1) end
            if InputPressed("pgup") then page=math.max(1,page-1) end
        end
    end
end

function update(dt)
    if not recording then return end
    local s=stats
    local y=GetPlayerTransform().pos[2]
    local eye=(GetPlayerCameraTransform or GetCameraTransform)().pos[2]-y
    local v=GetPlayerVelocity()
    local speed=math.sqrt(v[1]^2+v[3]^2)
    local ground=(IsPlayerGrounded or GetPlayerGroundContact)()
    local jumping=IsPlayerJumping and IsPlayerJumping()
    local crouch=GetPlayerCrouch and GetPlayerCrouch() or -1
    s.steps=s.steps+1
    s.t=s.t+dt
    s.base=s.base or y
    s.cmax=math.max(s.cmax,crouch)
    if ground then
        s.floor=y
        s.low,s.high=math.min(s.low,eye),math.max(s.high,eye)
        s.onGround=true
        if crouch>=0 and crouch<.05 then s.walk=math.max(s.walk,speed)
        elseif crouch>.95 then s.duck=math.max(s.duck,speed) end
        if s.jump then
            local j=s.jump
            if #jumps<150 then
                jumps[#jumps+1]=fmt("%.3f    %.3f    %.3f    %.3f    %.3f",j.start,s.t-j.start,j.peak-j.start,j.top-j.base,j.v)
            end
            s.jump=nil
        end
    elseif s.floor and not s.jump and (jumping or (s.lastGround and v[2]>.5)) then
        s.jump={start=s.t,base=s.floor,peak=s.t,top=y,v=v[2]}
    end
    s.lastGround=ground
    if s.jump and y>s.jump.top then s.jump.top,s.jump.peak=y,s.t end
    if s.steps<=600 then
        motion[#motion+1]=fmt("%.3f    |    %.3f    |    %.3f    |    %.3f    |    %.3f    |    %.3f    |    %d / %d",
            s.t,y-s.base,v[2],speed,eye,crouch,ground and 1 or 0,jumping and 1 or 0)
    end
    if s.steps%300==0 then environment(s.t) end
    if s.steps>=18000 then finish() end
end

function draw()
    if not recording and not visible then return end
    UiPush()
    UiTranslate(24,36)
    UiAlign("left top")
    UiScale(math.min(1,(UiWidth()-48)/1310,(UiHeight()-72)/540))
    UiColor(.04,.08,.12,.95)
    UiRect(recording and 455 or 1310,recording and 58 or 540)
    UiTranslate(15,14)
    UiFont("regular.ttf",22)
    UiColor(.4,1,.8)
    if recording then
        UiText(fmt("OpenTD   REC   %.2f s     K stop",stats.t))
    else
        UiText(fmt("OpenTD   %d/%d      PgUp / PgDn   pages      K   new run      L   hide",page,#pages))
        UiTranslate(0,35)
        UiColor(1,1,1)
        for line in string.gmatch(pages[page] or "K to record","[^\n]+") do
            UiPush()
            UiText(line)
            UiPop()
            UiTranslate(0,29)
        end
    end
    UiPop()
end
