function allay_companions:vultures/find_goal
tag @e[type=marker,tag=acv_goalnow] remove acv_busy
tag @e[type=marker,tag=acv_goalnow] remove acv_goalnow
scoreboard players set @s acv_mode 3
scoreboard players set @s acv_t 60
tp @s ~ ~ ~ ~180 0
scoreboard players set @s acv_flap 48
scoreboard players set @s acv_turn 0
execute store result score @s acv_tturn run random value -80..80
