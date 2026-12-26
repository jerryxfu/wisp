package net.jerryxf.wisp.client.net

/**
 * What every packet does, in plain words, in groups. A line is `name | what it does`, and after a
 * second `|` what goes wrong without it. The names are the game's own.
 *
 * A packet that is missing here, after an update of the game, still shows up in the list, in the
 * group "Other". `PacketsGameTest` says which ones those are.
 */
internal object PacketNames {
	val SENT = """
		# Moving
		move_player_pos | You move without turning
		move_player_rot | You turn without moving
		move_player_pos_rot | You move and turn
		move_player_status_only | You land or lift off without moving
		client_tick_end | Your game finished a tick | You get kicked as soon as you move
		player_input | You press or let go of a movement key
		player_command | You sprint, get out of bed, or open your elytra
		player_abilities | You start or stop flying in creative
		accept_teleportation | You confirm that the server moved you | You cannot move after a teleport
		move_vehicle | You move what you are riding
		paddle_boat | You paddle a boat
		player_loaded | Your world has finished loading | You cannot do anything at first
		# Menus and items
		container_click | You click in a menu
		container_close | You close a menu
		container_button_click | You press a button in a menu, such as an enchantment
		container_slot_state_changed | You switch a crafter slot on or off
		set_carried_item | You pick another hotbar slot
		bundle_item_selected | You pick an item in a bundle
		place_recipe | You click a recipe in the recipe book
		recipe_book_change_settings | You open or filter the recipe book
		recipe_book_seen_recipe | You looked at a new recipe
		rename_item | You type a name in an anvil
		select_trade | You pick a villager trade
		set_beacon | You pick a beacon effect
		edit_book | You write in a book
		sign_update | You write on a sign
		pick_item_from_block | You pick the block you look at
		pick_item_from_entity | You pick the entity you look at
		seen_advancements | You open the advancements
		# Blocks and fighting
		player_action | You mine a block, drop an item, or swap hands
		use_item_on | You right-click a block
		use_item | You right-click with an item
		interact | You right-click an entity
		attack | You hit an entity
		punch | You swing your arm
		# Chat and commands
		chat | You send a chat message
		chat_command | You send a command
		chat_command_signed | You send a command with a message in it
		chat_ack | You confirm which messages you saw | The server can kick you for chat out of order
		chat_session_update | Your key to sign messages
		command_suggestion | You ask for command suggestions
		# Connection
		keep_alive | You tell the server you are still there | You get kicked after about 15 seconds
		pong | You answer a ping from the server or its anticheat | An anticheat can kick you
		ping_request | Measures your ping, for Wisp and for F3 + 3 | Wisp cannot show your ping
		client_command | You respawn or ask for your statistics | You cannot respawn
		client_information | Your language, view distance and skin settings
		chunk_batch_received | You confirm that chunks arrived | No new chunks after a while
		custom_payload | A message from a mod
		custom_click_action | You click something in a dialog or in chat
		resource_pack | You accept or refuse a resource pack
		cookie_response | You give back data the server stored with you
		# Creative and operators
		set_creative_mode_slot | You take or move an item in creative
		change_game_mode | You ask for another game mode
		change_difficulty | You change the difficulty
		lock_difficulty | You lock the difficulty
		set_game_rule | You change a game rule
		set_command_block | You edit a command block
		set_command_minecart | You edit a minecart with a command block
		set_structure_block | You edit a structure block
		set_jigsaw_block | You edit a jigsaw block
		jigsaw_generate | You generate from a jigsaw block
		set_test_block | You edit a test block
		test_instance_block_action | You use a test instance block
		spectator_action | You click an entity as a spectator
		teleport_to_entity | You teleport to a player as a spectator
		block_entity_tag_query | You ask for the data of a block, with F3 + I
		entity_tag_query | You ask for the data of an entity, with F3 + I
		debug_subscription_request | You ask for debug data
	""".trimIndent()

	val RECEIVED = """
		# You
		login | You enter the world
		respawn | You respawn or change dimension
		player_position | The server moves you
		player_rotation | The server turns you
		player_look_at | The server makes you look at something
		player_abilities | Whether you can fly, and how fast
		set_health | Your health and hunger
		set_experience | Your experience
		set_held_slot | The server picks your hotbar slot
		set_camera | You look through another entity
		cooldown | An item cannot be used for a moment
		award_stats | Your statistics
		player_combat_enter | A fight starts
		player_combat_end | A fight ends
		player_combat_kill | You died
		# Menus and items
		open_screen | A menu opens
		mount_screen_open | The menu of a horse or another mount opens
		container_close | The server closes your menu
		container_set_content | Everything in a menu
		container_set_slot | One slot in a menu
		container_set_data | A number in a menu, such as furnace progress
		set_cursor_item | The item on your cursor
		set_player_inventory | One slot of your inventory
		merchant_offers | The trades of a villager
		open_book | A book opens
		open_sign_editor | A sign opens to write on
		# Entities
		add_entity | An entity appears
		remove_entities | Entities disappear
		move_entity_pos | An entity moves
		move_entity_rot | An entity turns
		move_entity_pos_rot | An entity moves and turns
		entity_position_sync | The exact place of an entity
		teleport_entity | An entity teleports
		rotate_head | An entity turns its head
		set_entity_motion | An entity gets another speed, such as knockback
		add_entity_motion | An entity gets a push on top of its speed, such as from an explosion
		set_entity_data | What an entity is like: burning, sneaking, its name
		set_equipment | What an entity wears and holds
		set_passengers | Who rides an entity
		set_entity_link | An entity is on a lead
		entity_event | Something happens to an entity, such as dying
		animate | An entity wakes up or takes a critical hit
		swing_animation | An entity swings its arm
		hurt_animation | An entity flinches
		damage_event | An entity takes damage
		update_attributes | Speed, maximum health and such of an entity
		update_mob_effect | An entity gets a potion effect
		remove_mob_effect | An entity loses a potion effect
		take_item_entity | Someone picks up an item
		move_minecart_along_track | A minecart rides along its track
		move_vehicle | The server moves what you are riding
		projectile_power | A fireball changes speed
		# Blocks and chunks
		level_chunk_with_light | A chunk with its light
		forget_level_chunk | A chunk goes away
		light_update | The light in a chunk changes
		block_update | One block changes
		section_blocks_update | Several blocks change
		block_entity_data | The data of a block, such as the text on a sign
		block_event | A block does something, such as a chest opening
		block_destruction | Cracks in a block someone else mines
		block_changed_ack | The server handled what you did to a block | Blocks you place or mine can look wrong
		add_transient_block | A block that shows for a moment
		chunk_batch_start | Chunks are coming
		chunk_batch_finished | Those were the chunks | No new chunks after a while
		chunks_biomes | The biomes of chunks
		set_chunk_cache_center | The chunk you are in
		set_chunk_cache_radius | The view distance of the server
		set_simulation_distance | How far away things still move
		# World
		set_time | The time of day and the clock of the server | Wisp cannot show TPS
		game_event | Rain, your game mode, and other changes
		explode | An explosion
		level_event | A sound or effect at a block
		level_particles | Particles
		sound | A sound at a place
		sound_entity | A sound from an entity
		stop_sound | Sounds stop
		change_difficulty | The difficulty
		game_rule_values | The game rules
		set_default_spawn_position | The world spawn, for your compass
		ticking_state | The tick rate, or frozen
		ticking_step | A few ticks while frozen
		initialize_border | The world border
		set_border_center | The world border moves
		set_border_lerp_size | The world border grows or shrinks
		set_border_size | The size of the world border
		set_border_warning_delay | When the border warns you, in time
		set_border_warning_distance | When the border warns you, in blocks
		map_item_data | What is on a map
		waypoint | A player or place on the locator bar
		post_effects | A filter over your screen
		# Chat and text
		system_chat | A message from the server
		player_chat | A message from a player
		disguised_chat | A message without a signature
		delete_chat | A message is removed
		custom_chat_completions | Extra words to complete in chat
		commands | All commands you can use
		command_suggestions | Suggestions for a command
		set_title_text | A title on your screen
		set_subtitle_text | The line under a title
		set_titles_animation | How long a title stays
		clear_titles | The title goes away
		set_action_bar_text | A line above your hotbar
		boss_event | A boss bar
		show_dialog | A dialog opens
		clear_dialog | A dialog closes
		# Scoreboard and players
		tab_list | The text above and below the player list
		player_info_update | Players in the player list, and their ping
		player_info_remove | Players leave the player list
		set_objective | A scoreboard is made or changed
		set_display_objective | Where a scoreboard is shown
		set_score | A score changes
		reset_score | A score goes away
		set_player_team | A team, with its colour and prefix
		# Recipes and advancements
		update_recipes | Recipe data for menus
		recipe_book_add | You unlock recipes
		recipe_book_remove | You lose recipes
		recipe_book_settings | Your recipe book settings
		place_ghost_recipe | See-through items of a recipe
		update_advancements | Your advancements
		select_advancements_tab | The server picks a tab of the advancements
		# Connection
		keep_alive | The server asks if you are still there | You get kicked after about 15 seconds
		ping | A ping from the server or its anticheat | An anticheat can kick you
		pong_response | The answer to your ping | Wisp cannot show your ping
		disconnect | The server kicks you, with the reason
		transfer | The server sends you to another server
		custom_payload | A message for a mod
		custom_report_details | Extra details for crash reports
		resource_pack_push | The server wants you to load a resource pack
		resource_pack_pop | The server removes a resource pack
		server_data | The description and icon of the server
		server_links | Links on the pause screen
		store_cookie | The server stores data with you
		cookie_request | The server asks for data it stored with you
		update_tags | Which blocks and items belong together
		low_disk_space_warning | The disk of the server is almost full
		# Debug and tests
		tag_query | The answer to F3 + I
		debug/block_value | Debug data of a block
		debug/chunk_value | Debug data of a chunk
		debug/entity_value | Debug data of an entity
		debug/event | Something for the debug view
		debug_sample | Tick times for the F3 charts
		game_test_highlight_pos | A block marked by a test
		test_instance_block_status | The state of a test block
	""".trimIndent()
}
