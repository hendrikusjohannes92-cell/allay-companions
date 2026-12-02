function allay_companions:vultures/find_goal
execute facing entity @e[type=marker,tag=acv_goalnow,limit=1] feet run tp @s ^ ^ ^0.16 ~ 0
scoreboard players set @s acv_tturn 0
scoreboard players set @s acv_turn 0
execute if entity @e[type=marker,tag=acv_goalnow,distance=..0.4] run function allay_companions:vultures/land
execute if score @s acv_mode matches 4 if score @s acv_t matches ..0 run function allay_companions:vultures/land
tag @e[type=marker,tag=acv_goalnow] remove acv_goalnow
