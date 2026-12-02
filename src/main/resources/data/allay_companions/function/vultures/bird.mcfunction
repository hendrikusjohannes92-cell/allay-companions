scoreboard players remove @s acv_t 1
execute if score @s acv_mode matches 0 run function allay_companions:vultures/soar
execute if score @s acv_mode matches 1 run function allay_companions:vultures/glide
execute if score @s acv_mode matches 2 run function allay_companions:vultures/perched
execute if score @s acv_mode matches 3 run function allay_companions:vultures/takeoff
execute if score @s acv_mode matches 4 run function allay_companions:vultures/flare
execute unless score @s acv_mode matches 2 run function allay_companions:vultures/bank
execute if score @s acv_flap matches 1.. run function allay_companions:vultures/flap
