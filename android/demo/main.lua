-- SPDX-License-Identifier: GPL-3.0-only
function init()
    SetString("level.objective", "Расчисти 6 блоков на башне")
end

function tick(dt)
    local n = GetInt("level.removed")
    if n >= 12 then
        SetString("level.objective", "Маяк работает! Задание выполнено.")
    elseif n >= 6 then
        SetString("level.objective", "Освободи ещё " .. (12 - n) .. " блоков для запуска")
    else
        SetString("level.objective", "Расчисти башню • " .. n .. " / 6")
    end
end
