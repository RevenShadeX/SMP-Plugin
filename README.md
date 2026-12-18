# SMP-Plugin

A lightweight Paper plugin targeting Minecraft 1.21.11 (Java 21).

## Features
- Native Minecraft dialog home manager: teleport, rename, and delete homes using real in-game GUI buttons.
- Create and rename buttons prefill commands; players only type the requested home name.
- Persistent homes saved by player UUID.
- Player teleport requests with native Accept/Deny dialog buttons.
- Spawn, back, and configurable teleport delay/cooldown.
- PvP combat tagging blocks teleport commands while tagged.
- No Vault or other plugin dependency.

## Commands
| Command | Description |
|---|---|
| `/homes` | Open the clickable home manager |
| `/sethome [name]` | Save a home at your location |
| `/home [name]` | Open manager or teleport to a home |
| `/home rename <old> <new>` | Rename a home |
| `/home delete <name>` | Delete a home |
| `/delhome <name>` | Delete a home |
| `/tp <player>`, `/tpa <player>` | Request to teleport to a player |
| `/tpahere <player>` | Request that a player teleport to you |
| `/tpaccept`, `/tpdeny` | Accept or deny the latest request |
| `/spawn` | Teleport to server spawn |
| `/setspawn` | Set server spawn (admin) |
| `/back` | Return to your previous location |

## Permissions
- `smp.homes` — use home commands (default: everyone)
- `smp.teleport` — use teleport commands (default: everyone)
- `smp.admin` — set spawn and bypass the home limit (default: operators)

## Configuration
Edit `plugins/SMP-Plugin/config.yml` to change home limits, teleport delay/cooldown, request expiry, and combat-tag duration.

## GUI compatibility
The home manager and teleport request screens use Paper's native Dialog API (Minecraft 1.21.6+). On the target Paper 1.21.11 server, players must join with Minecraft Java 1.21.6 or newer to receive these native dialogs. No client mod, resource pack, Vault, or extra plugin is required.

## Build
Run `mvn clean package` with Java 21. GitHub Actions also builds the JAR on pushes to `main`; download the `SMP-Plugin` artifact from the Actions run.

Copy the generated JAR from `target/` into the server's `plugins/` directory and restart Paper.
