-- SPDX-License-Identifier: GPL-3.0-only
local registry,pressed,frame={},nil,0
local prefix="savegame.mod.opentdprobe"
function GetInt(k) return registry[k] or 0 end
function GetString(k) return registry[k] or "" end
function SetString(k,v) registry[k]=v end
SetInt=SetString
function ClearKey(k) registry[k]=nil end
function InputPressed(k) return k==pressed end
function GetPlayerParam(k) return 7 end
function GetEnvironmentProperty(k)
    if k=="sundir" then error("unsupported") end
    if k=="fogcolor" then return .1,.2,.3 end
    return frame/60
end
function IsPlayerGrounded() return frame<60 or frame>=120 end
function IsPlayerJumping() return not IsPlayerGrounded() end
function GetPlayerCrouch() return frame>160 and 1 or 0 end
function GetPlayerTransform() return {pos={0,IsPlayerGrounded() and 0 or 1-((frame-90)/30)^2,0}} end
function GetPlayerCameraTransform() return {pos={0,GetPlayerTransform().pos[2]+2-GetPlayerCrouch(),0}} end
function GetPlayerVelocity() return {0,0,GetPlayerCrouch()==1 and 2 or 5} end
local function press(k) pressed=k tick() pressed=nil end
dofile("OpenTD Probe/main.lua")
init()
update(1/60)
assert(not registry[prefix.."count"])
press("k")
for n=1,18000 do frame=n update(1/60) end
assert(registry[prefix.."count"]==47)
local summary=registry[prefix.."p1"]
assert(summary:find("completed jumps 1") and summary:find("1.000    0.500    1.000",1,true))
assert(summary:find("dir %-") and summary:find("300.0s") and summary:find("crouching 2.000"))
assert(registry[prefix.."p47"]:find("10.000"))
init()
press("k")
update(1/60)
press("k")
assert(registry[prefix.."count"]==3 and not registry[prefix.."p47"])
print("Probe OK")
