scoreboard players set #blk acv_r 0
execute positioned ^ ^ ^10 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #blk acv_r 1
execute positioned ^ ^-1.5 ^7 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #blk acv_r 1
execute positioned ^2 ^ ^6 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #blk acv_r 2
execute positioned ^-2 ^ ^6 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #blk acv_r 2
execute positioned ^ ^ ^6 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #blk acv_r 2
execute positioned ^ ^ ^3 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #blk acv_r 3
scoreboard players set #rev acv_r 0
execute if score @s acv_turn matches 1.. positioned ^-4 ^ ^3 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #rev acv_r 1
execute if score @s acv_turn matches 1.. positioned ^-7 ^ ^2 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #rev acv_r 1
execute if score @s acv_turn matches ..-1 positioned ^4 ^ ^3 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #rev acv_r 1
execute if score @s acv_turn matches ..-1 positioned ^7 ^ ^2 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set #rev acv_r 1
execute if score #rev acv_r matches 1 run function allay_companions:vultures/reverse
execute positioned ^ ^-2 ^2 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players set @s acv_vy 10
execute unless block ~ ~ ~ #minecraft:replaceable run return run scoreboard players set @s acv_vy 80
execute if score #blk acv_r matches 0 run return 0
scoreboard players set #side acv_r 0
execute positioned ^7 ^ ^5 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players add #side acv_r 1
execute positioned ^9 ^ ^1 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players add #side acv_r 1
execute positioned ^-7 ^ ^5 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players remove #side acv_r 1
execute positioned ^-9 ^ ^1 unless block ~ ~ ~ #minecraft:replaceable run scoreboard players remove #side acv_r 1
execute if score #side acv_r matches 1.. run scoreboard players set @s acv_tturn 300
execute if score #side acv_r matches ..-1 run scoreboard players set @s acv_tturn -300
execute if score #side acv_r matches 0 if score @s acv_turn matches 0.. run scoreboard players set @s acv_tturn 300
execute if score #side acv_r matches 0 if score @s acv_turn matches ..-1 run scoreboard players set @s acv_tturn -300
execute if score #blk acv_r matches 2.. run scoreboard players operation @s acv_turn = @s acv_tturn
scoreboard players set @s acv_vy 10
execute if score #blk acv_r matches 3 run scoreboard players set @s acv_spd 18
execute if score @s acv_flap matches 0 if score #blk acv_r matches 2.. run scoreboard players set @s acv_flap 16
