scoreboard players remove @s acv_flap 1
scoreboard players operation #k acv_r = @s acv_flap
scoreboard players operation #k acv_r %= #8 acv_r
execute if score #k acv_r matches 7 run function allay_companions:vultures/model_flap_up
execute if score #k acv_r matches 6 run function allay_companions:vultures/model_flap_up2
execute if score #k acv_r matches 4 run function allay_companions:vultures/model_flap_up
execute if score #k acv_r matches 3 run function allay_companions:vultures/model_flap_flat
execute if score #k acv_r matches 2 run function allay_companions:vultures/model_flap_down
execute if score #k acv_r matches 0 run function allay_companions:vultures/model_flap_flat
execute if score @s acv_flap matches 0 if score @s acv_mode matches 0..1 run function allay_companions:vultures/model_glide
