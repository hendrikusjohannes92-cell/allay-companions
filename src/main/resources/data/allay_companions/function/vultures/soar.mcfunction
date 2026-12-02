execute store result score @s acv_y run data get entity @s Pos[1]
execute if score @s acv_y < @s acv_top run scoreboard players set @s acv_vy 5
execute if score @s acv_y >= @s acv_top run scoreboard players set @s acv_vy 0
scoreboard players set @s acv_spd 30
function allay_companions:vultures/avoid
function allay_companions:vultures/ease_turn
function allay_companions:vultures/move
execute if score @s acv_t matches ..0 run function allay_companions:vultures/decide
