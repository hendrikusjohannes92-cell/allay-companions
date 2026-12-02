tag @e[type=marker,tag=acv_pch,tag=!acv_busy,distance=..300,sort=random,limit=1] add acv_pick
execute unless entity @e[type=marker,tag=acv_pick] run return run function allay_companions:vultures/keep_soaring
scoreboard players operation @s acv_goal = @e[type=marker,tag=acv_pick,limit=1] acv_id
tag @e[type=marker,tag=acv_pick] add acv_busy
tag @e[type=marker,tag=acv_pick] remove acv_pick
scoreboard players set @s acv_mode 1
scoreboard players set @s acv_t 3000
