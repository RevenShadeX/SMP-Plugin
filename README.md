# SMP-Plugin

A lightweight Paper plugin targeting Minecraft 1.21.11 (Java 21).

## Features
- Inventory-based home list with clear left-click teleport and right-click management actions.
- `/sethome` opens a name-entry dialog with a Create Home button; the homes menu also has a Create Home button.
- Right-clicking a home opens a separate menu with Rename Home and Delete Home actions. Rename uses a name-entry dialog and delete asks for confirmation.
- Persistent homes saved by player UUID.
- Player teleport requests with native Accept/Deny dialog buttons.
- Spawn, back, and configurable teleport delay/cooldown.
- PvP combat tagging blocks teleport commands while tagged.
- No Vault or other plugin dependency.

## Commands
| Command | Description |
|---|---|
| `/homes` | Open your home inventory menu; left-click a home to teleport, right-click to manage it |
| `/sethome [name]` | Open the create-home dialog, or save a named home directly |
| `/home <name>` | Teleport directly to the named home |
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
The home list and management menus use standard server-side inventory GUIs. Home creation and renaming use Paper's native Dialog API (Minecraft 1.21.6+); players must join with Minecraft Java 1.21.6 or newer to receive those name-entry dialogs. No client mod, resource pack, Vault, or extra plugin is required.

## Build
Run `mvn clean package` with Java 21. GitHub Actions also builds the JAR on pushes to `main`; download the `SMP-Plugin` artifact from the Actions run.

Copy the generated JAR from `target/` into the server's `plugins/` directory and restart Paper.
