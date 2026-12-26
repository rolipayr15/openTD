-- SPDX-License-Identifier: GPL-3.0-only
-- Run with Lua 5.1. Optional output path writes the actual UI rectangles for test_export.js.
local registry,pressed,frame={},nil,0
local prefix="savegame.mod.opentdprobev2"
function GetInt(k) return registry[k] or 0 end
function GetString(k) return registry[k] or "" end
function SetString(k,v) registry[k]=v end
SetInt=SetString
function ClearKey(k) registry[k]=nil end
function InputDown(k) return frame==12 and k=="usetool" end
function InputPressed(k) return k==pressed end
function GetPlayerParam() return 7 end
function IsPlayerGrounded() return true end
function GetPlayerTransform() return {pos={120,12,340},rot={0,0,0,1}} end
GetCameraTransform=GetPlayerTransform
GetPlayerCameraTransform=GetPlayerTransform
function GetPlayerVelocity() return {frame/60,0,5} end
function GetPlayerVehicle() return 11 end
function GetVehicleBody() return 7 end
function GetVehicleParams() return {torque=3.5} end
function GetPlayerTool() return "hammer" end
function TransformToParentVec(t,v) return v end
function QueryRaycast() return true,4,{0,1,0},2 end
function GetShapeMaterialAtPosition() return "metal",1,1,1,1,3 end
function GetShapeMaterial() return "metal",1,1,1,1,.4,.35,.2,0 end
function GetShapeBody() return 4 end
function GetBodyMass() return 44 end
function GetShapeJoints() return {3} end
function GetJointLimits() return -1,1 end
function GetShapeLights() return {8} end
function IsLightActive() return true end
function GetEnvironmentProperty(k) if k=="sundir" then error("missing") end return 1,2,3 end
local function press(k) pressed=k tick(.01) pressed=nil end
dofile("OpenTD Probe/main.lua")
init()
press("k")
for n=1,325 do frame=n update(1/60) end
assert(registry[prefix.."count"]>1)
press("k")
local count=GetInt(prefix.."count")
local data=""
for i=1,count do data=data..GetString(prefix.."b"..i) end
for _,field in ipairs({"usetool=1","mass=44","param_torque=3.5","surface=metal/1/1/1/1/0.4/0.35/0.2/0",
    "limits=-1/1","lightActive=1","id=hammer","END complete"}) do assert(data:find(field,1,true),field) end
assert(not data:find("120,12,340"))
local stack,x,y,white={},0,0,false
local file=arg[1] and assert(io.open(arg[1],"w"))
function UiWidth() return 1440 end
function UiHeight() return 800 end
function UiPush() table.insert(stack,{x,y}) end
function UiPop() local p=table.remove(stack) x,y=p[1],p[2] end
function UiTranslate(a,b) x,y=x+a,y+b end
function UiColor(r,g,b) white=r==1 and g==1 end
function UiRect(w,h)
    if file then file:write(x," ",y," ",w," ",h," ",white and 1 or (w==1320 and 2 or 0),"\n") end
end
function UiAlign() end
function UiText() end
function UiFont() end
init()
press("o")
for i=1,count do
    draw()
    assert(#stack==0)
    if file then file:write("page\n") end
    tick(.21)
end
press("o")
if file then file:close() local ref=assert(io.open(arg[1]..".txt","w")) ref:write(data) ref:close() end
print("Export OK",count,#data)
