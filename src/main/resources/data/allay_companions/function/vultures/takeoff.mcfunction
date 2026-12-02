scoreboard players set @s acv_vy -6
execute if score @s acv_t matches ..44 run scoreboard players set @s acv_vy 8
scoreboard players set @s acv_spd 34
execute if score @s acv_t matches ..50 run function allay_companions:vultures/avoid
function allay_companions:vultures/ease_turn
function allay_companions:vultures/move
execute if score @s acv_t matches ..0 run function allay_companions:vultures/end_takeoff
