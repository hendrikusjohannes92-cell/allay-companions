tag @s add acv_me
execute as @e[type=marker,tag=acv_pt] if score @s acv_id = @e[type=item_display,tag=acv_me,limit=1] acv_goal run tag @s add acv_goalnow
tag @s remove acv_me
