execute store result score @s acv_r run random value 0..99
execute if score @s acv_y < @s acv_top if score @s acv_r matches 0..69 run return run function allay_companions:vultures/keep_soaring
execute if score @s acv_r matches 0..39 run return run function allay_companions:vultures/keep_soaring
execute if score @s acv_r matches 40..79 run return run function allay_companions:vultures/go_thermal
function allay_companions:vultures/go_perch
