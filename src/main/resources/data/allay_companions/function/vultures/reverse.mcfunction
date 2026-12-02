scoreboard players operation @s acv_turn *= #-1 acv_r
scoreboard players operation @s acv_tturn = @s acv_turn
execute if entity @s[tag=acv_ccw] run return run tag @s remove acv_ccw
tag @s add acv_ccw
