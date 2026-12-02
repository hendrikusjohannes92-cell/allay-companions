tag @e[type=marker,tag=acv_th,distance=..300,sort=random,limit=1] add acv_pick
scoreboard players operation @s acv_goal = @e[type=marker,tag=acv_pick,limit=1] acv_id
tag @e[type=marker,tag=acv_pick] remove acv_pick
scoreboard players set @s acv_mode 1
scoreboard players set @s acv_t 2400
