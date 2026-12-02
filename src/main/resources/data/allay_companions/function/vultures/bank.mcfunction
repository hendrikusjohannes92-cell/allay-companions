scoreboard players operation #b acv_r = @s acv_turn
scoreboard players operation #b acv_r /= #50 acv_r
execute if score #b acv_r matches 4.. run scoreboard players set #b acv_r 3
execute if score #b acv_r matches ..-4 run scoreboard players set #b acv_r -3
execute if score #rinv acv_r matches 1 run scoreboard players operation #b acv_r *= #-1 acv_r
execute if score #b acv_r = @s acv_roll run return 0
scoreboard players operation @s acv_roll = #b acv_r
execute if score #b acv_r matches -3 run function allay_companions:vultures/roll_m3
execute if score #b acv_r matches -2 run function allay_companions:vultures/roll_m2
execute if score #b acv_r matches -1 run function allay_companions:vultures/roll_m1
execute if score #b acv_r matches 0 run function allay_companions:vultures/roll_0
execute if score #b acv_r matches 1 run function allay_companions:vultures/roll_1
execute if score #b acv_r matches 2 run function allay_companions:vultures/roll_2
execute if score #b acv_r matches 3 run function allay_companions:vultures/roll_3
