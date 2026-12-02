execute store result score @s acv_t run random value 100..300
execute store result score @s acv_tturn run random value 55..140
execute if entity @s[tag=acv_ccw] run scoreboard players operation @s acv_tturn *= #-1 acv_r
execute store result score @s acv_r run random value 0..9
execute if score @s acv_r matches 0..1 run scoreboard players set @s acv_flap 16
