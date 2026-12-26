-- SPDX-License-Identifier: GPL-3.0-only
function init()
    UiSetAccent(1, 0.76, 0.32)
    UiShowCrosshair(true)
    UiShowObjective(true)
end
function tick(dt)
    UiSetLabel("Выбито при столкновениях  ·  " .. GetInt("level.broken"))
end
