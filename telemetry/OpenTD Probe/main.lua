-- SPDX-License-Identifier: GPL-3.0-only
-- Single-player global mod. No changes to player, level or environment.
local key = "savegame.mod.opentdprobe"
local recording, visible, page = false, false, 1
local pages, motion, sky, jumps, stats
local fmt = string.format

-- Values are limited to local gameplay measurements. No registry enumeration.
local logKey=key.."v2"
local chunks,tail,stored,run,limited,prev,origin,export,elapsed,frame,runs
local size,limit=992,272
local function append(line,final)
    if limited and not final then return end
    line=line.."\n"
    if #chunks*size+#tail+#line>(limit-32)*size and not final then
        limited=true
        line="LIMIT detail budget exhausted\n"
    end
    tail=tail..line
    while #tail>=size do
        chunks[#chunks+1]=string.sub(tail,1,size)
        tail=string.sub(tail,size+1)
    end
end

local function checkpoint()
    for i=stored+1,#chunks do SetString(logKey.."b"..i,chunks[i]) end
    stored=#chunks
    if #tail>0 then SetString(logKey.."b"..(stored+1),tail) end
    local n=stored+(#tail>0 and 1 or 0)
    local old=math.min(limit,GetInt(logKey.."count"))
    SetInt(logKey.."count",n)
    SetInt(logKey.."run",run)
    for i=n+1,old do ClearKey(logKey.."b"..i) end
end

local function beginLog()
    chunks,tail,stored,limited,prev,origin={}, "",0,false,{},nil
    run=(GetInt(logKey.."run")%999999)+1
    append("OpenTD Probe 2 | single player | seconds | relative positions | - unavailable")
    append("M time dx dy dz vx vy vz eye crouch grounded jumping pitch yaw")
    append("D time group changed_fields (unchanged fields retain previous value)")
    append("J start airtime time_to_peak rise initial_vy")
end

local function short(x)
    if type(x)=="number" then return fmt("%.5g",x) end
    if type(x)=="boolean" then return x and "1" or "0" end
    if type(x)=="string" then return (string.sub(x,1,48):gsub("[^%w_.%-]","_")) end
    if type(x)=="table" and type(x[1])=="number" then
        local v={}
        for i=1,math.min(4,#x) do v[i]=fmt("%.5g",x[i]) end
        return table.concat(v,",")
    end
    return "-"
end

local function call(fn,...)
    if type(fn)~="function" then return nil end
    if not pcall then return fn(...) end
    local ok,a,b,c,d,e,f,g,h,i=pcall(fn,...)
    if ok then return a,b,c,d,e,f,g,h,i end
end

local function relative(pos)
    if pos and origin then return {pos[1]-origin[1],pos[2]-origin[2],pos[3]-origin[3]} end
end

local function valid(id)
    return type(id)=="number" and id>0 and (not IsHandleValid or IsHandleValid(id))
end

local function group(name)
    local fields={}
    local function put(label,a,b,c,d,e,f,g,h,i)
        local values={short(a)}
        for _,v in ipairs({b,c,d,e,f,g,h,i}) do values[#values+1]=short(v) end
        local k=name.."."..label
        local value=table.concat(values,"/")
        if prev[k]~=value then
            fields[#fields+1]=label.."="..value
            prev[k]=value
        end
    end
    local function pose(label,t)
        if t then put(label,relative(t.pos),t.rot) else put(label,nil) end
    end
    local function commit()
        if #fields>0 then append(fmt("D %.3f %s ",stats.t,name)..table.concat(fields," ")) end
    end
    return put,pose,commit
end

local function sampleWorld(pos)
    local put,pose,commit=group("world")
    put("version",call(GetVersion))
    put("gravity",call(GetGravity))
    put("area",call(GetBoundaryArea))
    local lo,hi=call(GetBoundaryBounds)
    put("bounds",relative(lo),relative(hi))
    put("wind",call(GetWindVelocity,pos))
    put("water",call(IsPointInWater,pos))
    put("boundary",call(IsPointInBoundaries,pos))
    put("fireCount",call(GetFireCount))
    local hit,point=call(QueryClosestFire,pos,30)
    put("fire",hit,hit and relative(point) or nil)
    local volume,source=call(GetLastSound)
    put("sound",volume,relative(source))
    local env="rain fogcolor"
    if pcall then env=env.." sunbrightness sundir suncolor sunsize skyboxbrightness skyboxrot fogtype fogparams fogscale snow wetness puddleamount puddlesize slippery waterhurt nightlight ambient" end
    for name in string.gmatch(env,"%S+") do put(name,call(GetEnvironmentProperty,name)) end
    for name in string.gmatch(pcall and "saturation colorbalance brightness contrast bloom gamma" or "saturation colorbalance","%S+") do
        put("post_"..name,call(GetPostProcessingProperty,name))
    end
    commit()
end

local function samplePlayer(pos)
    local put,pose,commit=group("player")
    for name in string.gmatch("health healthRegeneration walkingSpeed jumpSpeed godMode friction frictionMode flyMode flashlightAllowed disableInteract collisionMask","%S+") do
        put(name,call(GetPlayerParam,name))
    end
    put("hp",call(GetPlayerHealth))
    put("walk",call(GetPlayerWalkingSpeed))
    put("crouchScale",call(GetPlayerCrouchSpeedScale))
    put("hurtScale",call(GetPlayerHurtSpeedScale))
    put("up",call(GetPlayerUp))
    put("fps",call(GetFps))
    put("dt",call(GetTimeStep))
    put("canUse",call(GetPlayerCanUseTool))
    put("vehicle",call(GetPlayerVehicle))
    put("screen",call(GetPlayerScreen))
    local held=call(GetPlayerGrabBody)
    put("grab",call(GetPlayerGrabShape),held)
    if valid(held) then put("grabPoint",relative(call(GetPlayerGrabPoint))) end
    put("interact",call(GetPlayerInteractShape),call(GetPlayerInteractBody))
    put("pick",call(GetPlayerPickShape),call(GetPlayerPickBody))
    local contact,shape,point,normal=call(GetPlayerGroundContact)
    put("ground",contact,shape,relative(point),normal)
    if contact and valid(shape) then put("groundMat",call(GetShapeMaterialAtPosition,shape,point)) end
    local flash=call(GetFlashlight)
    if valid(flash) then put("flash",call(IsLightActive,flash)) end
    local aim,from,to,dir,normal,dist,entity,mat=call(GetPlayerAimInfo,pos,40)
    put("aim",aim,dist,mat)
    if aim then put("aimDir",dir,normal) end
    pose("eye",call(GetPlayerEyeTransform))
    pose("view",call(GetCameraTransform))
    pose("camera",call(GetPlayerCameraTransform))
    pose("body",call(GetPlayerTransformWithPitch))
    pose("rig",call(GetPlayerRigWorldTransform))
    commit()
end

local function sampleTool()
    local put,pose,commit=group("tool")
    local tool=call(GetPlayerTool)
    put("id",tool)
    if type(tool)=="string" and tool~="" then
        put("ammo",call(GetToolAmmo,tool))
        put("pickup",call(GetToolAmmoPickupAmount,tool))
        put("enabled",call(IsToolEnabled,tool))
    end
    local body=call(GetToolBody)
    put("body",body)
    if valid(body) then
        pose("pose",call(GetBodyTransform,body))
        local r,l=call(GetToolHandPoseLocalTransform)
        put("right",r and r.pos,r and r.rot)
        put("left",l and l.pos,l and l.rot)
    end
    commit()
end

local function sampleVehicle()
    local id=call(GetPlayerVehicle)
    local put,pose,commit=group("vehicle")
    put("id",id)
    if valid(id) then
        pose("pose",call(GetVehicleTransform,id))
        put("body",call(GetVehicleBody,id))
        put("health",call(GetVehicleHealth,id))
        put("steer",call(GetVehicleSteering,id))
        put("drive",call(GetVehicleDrive,id))
        put("driver",call(IsPlayerVehicleDriver,id))
        put("passenger",call(IsPlayerVehiclePassenger,id))
        put("seats",call(GetVehiclePassengerCount,id))
        local parts=call(GetVehicleBodies,id)
        put("bodies",parts and #parts)
        put("localDriverPos",call(GetVehicleDriverPos,id))
        local params=call(GetVehicleParams,id)
        if type(params)=="table" then
            for k,v in pairs(params) do
                if type(k)=="string" and (type(v)=="number" or type(v)=="boolean") then put("param_"..short(k),v) end
            end
        end
    end
    commit()
end

local function sampleBody(body,pos)
    local put,pose,commit=group("body")
    put("id",body)
    if valid(body) then
        pose("pose",call(GetBodyTransform,body))
        put("mass",call(GetBodyMass,body))
        put("dynamic",call(IsBodyDynamic,body))
        put("active",call(IsBodyActive,body))
        put("broken",call(IsBodyBroken,body))
        put("anchored",call(IsBodyJointedToStatic,body))
        put("velocity",call(GetBodyVelocity,body))
        put("angular",call(GetBodyAngularVelocity,body))
        put("pointVelocity",call(GetBodyVelocityAtPos,body,pos))
        put("localCOM",call(GetBodyCenterOfMass,body))
        put("vehicle",call(GetBodyVehicle,body))
        local lo,hi=call(GetBodyBounds,body)
        put("bounds",relative(lo),relative(hi))
        local parts=call(GetBodyShapes,body)
        put("shapes",parts and #parts)
        local found,closest,normal=call(GetBodyClosestPoint,body,pos)
        if found then put("closest",relative(closest),normal) end
    end
    commit()
end

local function sampleTarget(pos)
    local put,pose,commit=group("target")
    local camera=call(GetCameraTransform)
    local hit,dist,normal,shape,point
    if camera and TransformToParentVec then
        local dir=TransformToParentVec(camera,{0,0,-1})
        hit,dist,normal,shape=call(QueryRaycast,camera.pos,dir,40)
        if hit then
            point={}
            for i=1,3 do point[i]=camera.pos[i]+dir[i]*(dist+.005) end
        end
        local wet,depth=call(QueryRaycastWater,camera.pos,dir,40)
        put("water",wet,depth)
        local rope,length,joint=call(QueryRaycastRope,camera.pos,dir,40)
        put("rope",rope,length)
        if rope and valid(joint) then
            put("ropePoints",call(GetRopeNumberOfPoints,joint))
            local lo,hi=call(GetRopeBounds,joint)
            put("ropeBounds",relative(lo),relative(hi))
        end
    end
    put("ray",hit,dist,normal)
    if not hit then shape=call(GetPlayerPickShape) end
    put("shape",shape)
    local body
    if valid(shape) then
        body=call(GetShapeBody,shape)
        put("body",body)
        put("size",call(GetShapeSize,shape))
        put("voxels",call(GetShapeVoxelCount,shape))
        put("broken",call(IsShapeBroken,shape))
        put("disconnected",call(IsShapeDisconnected,shape))
        local lo,hi=call(GetShapeBounds,shape)
        put("bounds",relative(lo),relative(hi))
        local localPose=call(GetShapeLocalTransform,shape)
        if localPose then put("localRotation",localPose.rot) end
        put("collision",call(GetShapeCollisionFilter,shape))
        pose("pose",call(GetShapeWorldTransform,shape))
        if point then
            local mat,r,g,b,a,entry=call(GetShapeMaterialAtPosition,shape,point)
            put("material",mat,r,g,b,a,entry)
            if entry and entry>0 then put("surface",call(GetShapeMaterial,shape,entry)) end
        end
        local joints=call(GetShapeJoints,shape)
        local joint=joints and joints[1]
        put("joints",joints and #joints,joint)
        if valid(joint) then
            put("jointType",call(GetJointType,joint))
            put("other",call(GetJointOtherShape,joint,shape))
            put("jointBroken",call(IsJointBroken,joint))
            put("limits",call(GetJointLimits,joint))
            put("movement",call(GetJointMovement,joint))
        end
        local lights=call(GetShapeLights,shape)
        local light=lights and lights[1]
        put("lights",lights and #lights,light)
        if valid(light) then
            pose("lightPose",call(GetLightTransform,light))
            put("lightActive",call(IsLightActive,light))
            put("lit",call(IsPointAffectedByLight,light,pos))
        end
    end
    commit()
    local grabbed=call(GetPlayerGrabBody)
    local vehicle=call(GetPlayerVehicle)
    if valid(grabbed) then
        body,point=grabbed,call(GetPlayerGrabPoint)
    elseif valid(vehicle) then
        body,point=call(GetVehicleBody,vehicle),pos
    end
    sampleBody(body,point or pos)
end

local function measure(pos,v,eye,crouch,ground,jump)
    local n=stats.steps
    origin=origin or pos
    if not limited then
        if n<=600 or n%12==0 then
            local p=relative(pos)
            append(fmt("M %.3f %s %s %s %s %s %s %s %s %d %d %s %s",stats.t,
                short(p[1]),short(p[2]),short(p[3]),short(v[1]),short(v[2]),short(v[3]),short(eye),
                short(crouch),ground and 1 or 0,jump and 1 or 0,short(call(GetPlayerPitch)),short(call(GetPlayerYaw))))
        end
        local action=false
        if InputDown then
            local put,_,commit=group("action")
            for name in string.gmatch("jump crouch usetool grab interact flashlight handbrake vehicleaction","%S+") do
                local down=InputDown(name)
                if name=="usetool" and down and prev["action.usetool"]~="1" then action=true end
                put(name,down)
            end
            commit()
        end
        if n==1 or n%60==0 then samplePlayer(pos) end
        if n==1 or n%300==0 then sampleWorld(pos) end
        if action or n==1 or n%(n<=600 and 6 or 30)==0 then sampleTool() end
        if action or n==1 or n%30==0 then sampleTarget(pos) sampleVehicle() end
    end
    if n%300==0 then checkpoint() end
end

-- Transfer pages are opaque UI rectangles. One cell per bit, 128 x 64.
local function packet(index)
    local data=GetString(logKey.."b"..index)
    local header=fmt("OTP2%06d%04d%04d%04d",GetInt(logKey.."run"),index,export,#data)
    local a,b=1,0
    local text=header..data
    for i=1,#text do
        a=(a+string.byte(text,i))%65521
        b=(b+a)%65521
    end
    return header..fmt("%05d%05d",a,b)..data
end

local function prepare()
    local bytes=packet(frame)
    runs={}
    for y=0,63 do
        local first=nil
        for x=0,128 do
            local byte=string.byte(bytes,16*y+math.floor(x/8)+1) or 0
            local white=x<128 and math.floor(byte/2^(7-x%8))%2==1
            if white and not first then first=x end
            if not white and first then
                runs[#runs+1]={first+2,y+2,x-first}
                first=nil
            end
        end
    end
end

local function showPacket()
    local w,h=UiWidth(),UiHeight()
    local unit=math.max(1,math.floor(math.min(w/144,h/80)))
    UiPush()
    UiAlign("left top")
    UiColor(0,0,0,1)
    UiRect(w,h)
    UiTranslate(math.floor((w-132*unit)/2),math.floor((h-68*unit)/2))
    UiColor(1,0,1,1)
    UiRect(132*unit,68*unit)
    UiPush()
    UiTranslate(unit,unit)
    UiColor(0,0,0,1)
    UiRect(130*unit,66*unit)
    UiPop()
    UiColor(1,1,1,1)
    for _,r in ipairs(runs) do
        UiPush()
        UiTranslate(r[1]*unit,r[2]*unit)
        UiRect(r[3]*unit,unit)
        UiPop()
    end
    UiTranslate(0,68*unit+4)
    UiFont("regular.ttf",20)
    UiText(fmt("OpenTD Probe     %d / %d      O   exit",frame,export))
    UiPop()
end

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
    beginLog()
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
    append("SUMMARY "..report[1].." | "..report[2].." | "..report[3].." | "..report[4],true)
    for _,row in ipairs(jumps) do append("J "..row,true) end
    for _,row in ipairs(sky) do append("ENV "..row,true) end
    append("END "..(limited and "detail_limit" or "complete"),true)
    checkpoint()
end

function tick(dt)
    if not recording and InputPressed("o") then
        if export then export=nil return end
        local count=GetInt(logKey.."count")
        if count>0 and count<=limit then
            export,elapsed,frame=count,0,1
            prepare()
        end
        return
    end
    if export then
        elapsed=elapsed+(dt or 0)
        if elapsed>=.2 then
            elapsed,frame=0,frame%export+1
            prepare()
        end
        return
    end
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
    local pos=GetPlayerTransform().pos
    local y=pos[2]
    local eye=(GetPlayerCameraTransform or GetCameraTransform)().pos[2]-y
    local v=GetPlayerVelocity()
    local speed=math.sqrt(v[1]^2+v[3]^2)
    local ground=(IsPlayerGrounded or GetPlayerGroundContact)()
    local jumping=IsPlayerJumping and IsPlayerJumping()
    local crouch=GetPlayerCrouch and GetPlayerCrouch() or -1
    s.steps=s.steps+1
    s.t=s.t+dt
    measure(pos,v,eye,crouch,ground,jumping)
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
    if export then showPacket() return end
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
        UiText(fmt("OpenTD   %d/%d      PgUp / PgDn   pages      K   new run      L   hide      O   export",page,#pages))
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
