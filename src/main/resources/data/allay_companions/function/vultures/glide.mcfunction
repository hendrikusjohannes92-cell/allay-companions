function allay_companions:vultures/find_goal
execute unless entity @e[type=marker,tag=acv_goalnow] run return run function allay_companions:vultures/abort
function allay_companions:vultures/goal_delta
function allay_companions:vultures/steer
scoreboard players operation #vy acv_r = #gy acv_r
scoreboard players operation #vy acv_r *= #2 acv_r
execute if score #vy acv_r matches ..-13 run scoreboard players set #vy acv_r -12
execute if score #vy acv_r matches 7.. run scoreboard players set #vy acv_r 6
execute if score #vy acv_r matches 1.. if score @s acv_flap matches 0 run scoreboard players set @s acv_flap 16
scoreboard players operation @s acv_vy = #vy acv_r
scoreboard players set @s acv_spd 46
execute if score #vy acv_r matches ..-8 run scoreboard players set @s acv_spd 55
execute unless score #d2 acv_r matches ..144 run function allay_companions:vultures/avoid
function allay_companions:vultures/ease_turn
function allay_companions:vultures/move
execute if score @s acv_goal matches ..99 if score #d2 acv_r matches ..225 run function allay_companions:vultures/enter_thermal
execute if score @s acv_goal matches 100.. if score #d2 acv_r matches ..100 if score #gy acv_r matches -8..4 run function allay_companions:vultures/start_flare
execute if score @s acv_mode matches 1 if score @s acv_t matches ..0 run function allay_companions:vultures/abort
tag @e[type=marker,tag=acv_goalnow] remove acv_goalnow
