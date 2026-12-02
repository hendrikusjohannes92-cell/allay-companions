execute store result score @s acv_r run random value 0..299
execute if score @s acv_r matches 0 run tp @s ~ ~ ~ ~25 0
execute if score @s acv_r matches 1 run tp @s ~ ~ ~ ~-25 0
execute if score @s acv_r matches 2..3 run function allay_companions:vultures/model_flap_up
execute if score @s acv_r matches 4..9 run function allay_companions:vultures/model_perch
execute if score @s acv_t matches ..0 run function allay_companions:vultures/start_takeoff
