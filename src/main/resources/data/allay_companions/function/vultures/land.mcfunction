tp @s @e[type=marker,tag=acv_goalnow,limit=1]
function allay_companions:vultures/model_perch
function allay_companions:vultures/roll_0
scoreboard players set @s acv_roll 0
scoreboard players set @s acv_mode 2
execute store result score @s acv_t run random value 600..3000
