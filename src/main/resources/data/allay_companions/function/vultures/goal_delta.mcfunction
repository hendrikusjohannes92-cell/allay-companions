execute store result score #gx acv_r run data get entity @e[type=marker,tag=acv_goalnow,limit=1] Pos[0]
execute store result score #gy acv_r run data get entity @e[type=marker,tag=acv_goalnow,limit=1] Pos[1]
execute store result score #gz acv_r run data get entity @e[type=marker,tag=acv_goalnow,limit=1] Pos[2]
execute store result score @s acv_x run data get entity @s Pos[0]
execute store result score @s acv_y run data get entity @s Pos[1]
execute store result score @s acv_z run data get entity @s Pos[2]
scoreboard players operation #gx acv_r -= @s acv_x
scoreboard players operation #gy acv_r -= @s acv_y
scoreboard players operation #gz acv_r -= @s acv_z
scoreboard players operation #d2 acv_r = #gx acv_r
scoreboard players operation #d2 acv_r *= #gx acv_r
scoreboard players operation #t acv_r = #gz acv_r
scoreboard players operation #t acv_r *= #gz acv_r
scoreboard players operation #d2 acv_r += #t acv_r
