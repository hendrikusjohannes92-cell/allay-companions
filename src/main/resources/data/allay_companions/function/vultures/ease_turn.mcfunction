scoreboard players operation #d acv_r = @s acv_tturn
scoreboard players operation #d acv_r -= @s acv_turn
execute if score #d acv_r matches 7.. run scoreboard players set #d acv_r 6
execute if score #d acv_r matches ..-7 run scoreboard players set #d acv_r -6
scoreboard players operation @s acv_turn += #d acv_r
