# Tools and settings

## Settings

Each group of tools has a switch in `config/mcpcraft.json`. Restart the game after changing one.

| Setting | Default | Tools |
|---|---|---|
| `enableWorldWrite` | on | set, fill, time, weather, summon |
| `enableCommands` | on | `run_command` |
| `enablePlayerAdmin` | on | teleport, give, game mode, effects, kick |
| `enableChat` | on | chat |
| `enablePlayerControl` | on | movement, interaction, inventory, navigation, recording, joining worlds |
| `enableVision` | on | screenshots, scene |
| `enableAgent` | on | memory, goals, jobs, containers, building |
| `enableScripts` | on | scripts and skills |
| `enableUiControl` | off | clicking buttons in menus |
| `enableDevTools` | off | registries, logs, tick control, mob brains |
| `enableSupervisedControl` | off | supervised actions |

`supervisedWorlds` lists the save folders `supervised_enter_world` may open, `supervisedCommands` the commands `supervised_command` may run.

## On someone else's server

Minecraft sends your client every block, mob and player nearby, also those behind walls. In singleplayer the AI can use all
of it. On a server that isn't yours, three things are off until the server allows them:

| Tag | What it allows | Without it |
|---|---|---|
| `allow_hidden_blocks` | blocks you can't see | only blocks you could see from where you stand, up to 64 blocks away |
| `allow_hidden_entities` | mobs, players and items behind walls, invisible ones too | only those in your line of sight |
| `allow_pvp` | fighting players | no attacking, clicking or aiming at players, no bows, spears or things to throw, no `attack` and `use` keys in `run_sequence` |

All tools and scripts follow this. `get_status` shows it as `hiddenBlocks`, `hiddenEntities` and `pvp`. Fighting mobs in
sight with `attack_entity` always works.

If you run a server and want to allow more, copy [`server-datapack/mcpcraft-allow`](../server-datapack/mcpcraft-allow) into
`world/datapacks`, delete the files in `data/mcpcraft/tags/block` for what you don't want to allow, and run `/reload`. The
server doesn't need MCPCraft for this. To take it back, delete the folder and run `/reload` again.

The path planner still sees all loaded blocks, so that it doesn't dig into lava. It never tells the AI about them.

## Tools

- **Info:** get_status, list_capabilities, getdiagnostic, poll_events, open_dashboard
- **World:** get_block, get_blocks_region, find_blocks, raycast, get_time_and_weather, list_dimensions, set_block, fill_blocks, set_time, set_weather
- **Entities:** query_entities, get_entity, summon_entity, remove_entity
- **Players:** list_players, get_player, teleport_player, give_item, set_gamemode, apply_effect, message_player, kick_player
- **Commands and chat:** run_command, send_chat, show_message, get_recent_chat
- **Yourself:** get_self, get_inventory, get_equipment, get_status_effects
- **Control:** set_movement, stop_movement, look, look_at, jump, start_using_item, stop_using_item, run_sequence, sequence_status
- **Navigation:** navigate_to, navigation_status, stop_navigation
- **Interaction:** break_block, place_block, place_block_at, use_item, attack_entity, use_entity, drop_held_item
- **Inventory:** select_hotbar_slot, drop_slot, swap_slots, open_container, container_transfer, close_container
- **Vision:** screenshot, describe_scene
- **Memory and goals:** agent_brief, observe, map_view, surroundings, remember, recall, memory_update, memory_verify, goal_add, goal_update, goal_list, explore_next
- **Jobs:** travel_to, explore, collect_blocks, craft_item, job_status, job_cancel, plan_craft, get_recipes
- **Building:** build_plan, build_verify, build_structure, import_schematic, export_schematic
- **Scripts:** run_script, save_skill, list_skills, run_skill, delete_skill
- **Recording:** start_recording, stop_recording, recording_status
- **Session and menus:** get_screen, close_screen, list_worlds, join_world, get_ui, click_widget, set_text_field
- **Development:** list_mods, list_registry, read_log, read_crash_report, tick_control, watch_blocks, inspect_mob_brain
- **Supervised:** supervised_status, supervised_stop, supervised_read_block, supervised_set_block, supervised_command, supervised_reconcile, supervised_input, supervised_enter_world, supervised_leave_world

On a dedicated server you only get the server's tools. On a server that isn't yours you only get the client's.

`getdiagnostic` reports:

- from the client: FPS (now, average, one percent low), frame times, GPU, memory, ping, loaded chunks and entities
- from the server: TPS and tick times, and chunks and entities per dimension
- a warning for each thing that looks wrong

Memory, maps, plans, skills and schematics are kept per world in `~/.mcpcraft`.

`inspect_mob_brain` shows names such as `class_1361` for goals on Fabric 1.21.11. The game has no readable ones there.
