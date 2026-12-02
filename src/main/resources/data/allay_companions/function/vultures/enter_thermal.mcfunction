scoreboard players set @s acv_mode 0
function allay_companions:vultures/pick_top
execute store result score @s acv_r run random value 0..1
execute if score @s acv_r matches 0 run tag @s add acv_ccw
execute if score @s acv_r matches 1 run tag @s remove acv_ccw
function allay_companions:vultures/keep_soaring
scoreboard players set @s acv_t 400
