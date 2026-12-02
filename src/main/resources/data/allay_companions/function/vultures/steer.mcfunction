summon marker ~ ~ ~ {Tags:["acv_probe"]}
execute as @e[type=marker,tag=acv_probe,limit=1] at @s facing entity @e[type=marker,tag=acv_goalnow,limit=1] feet run tp @s ~ ~ ~ ~ ~
execute store result score #want acv_r run data get entity @e[type=marker,tag=acv_probe,limit=1] Rotation[0] 100
kill @e[type=marker,tag=acv_probe]
execute store result score @s acv_yaw run data get entity @s Rotation[0] 100
scoreboard players operation #want acv_r -= @s acv_yaw
execute if score #want acv_r matches 18001.. run scoreboard players operation #want acv_r -= #36000 acv_r
execute if score #want acv_r matches ..-18001 run scoreboard players operation #want acv_r += #36000 acv_r
scoreboard players operation #want acv_r /= #15 acv_r
execute if score #want acv_r matches 251.. run scoreboard players set #want acv_r 250
execute if score #want acv_r matches ..-251 run scoreboard players set #want acv_r -250
scoreboard players operation @s acv_tturn = #want acv_r
