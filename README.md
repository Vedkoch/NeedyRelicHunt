# Needy RelicHunt

Ancient relic discovery and collection plugin for Paper. Copyright (c) 2026 ifyouneedme_, all rights reserved
(see `LICENSE`).

> **Build status:** this source has **not been compiled, tested or run on a server**. API names were checked
> by reading Paper's source for 26.3, which is not a substitute for a compiler. Build it, run the tests and
> try it on a test server before using it on a real one.

## Requirements

| | |
|---|---|
| Server | Paper 26.3 |
| Java | JDK 25 |
| Other plugins | none |

Folia is not supported.

## Build

```bash
./gradlew build          # Windows: gradlew.bat build
```

This compiles, runs the tests and writes `build/libs/NeedyRelicHunt.jar`. The first run downloads Gradle and
the dependencies. Nothing is shaded: Paper already ships the SQLite and MySQL drivers.

## Install

1. Copy the jar into `plugins/` and start the server.
2. Edit the files in `plugins/NeedyRelicHunt/`.
3. Run `/relichunt reload` (storage settings need a restart).

## Commands

`/rh` is an alias of `/relichunt`.

| Command | Permission | Default |
|---|---|---|
| `/relichunt` (opens the collection) | `relichunt.use` | everyone |
| `collection` | `relichunt.collection` | everyone |
| `discover` | `relichunt.discover` | everyone |
| `claim` | `relichunt.claim` | everyone |
| `stats [player\|top]` | `relichunt.stats` (`.others` for other players) | everyone / op |
| `help` | `relichunt.use` | everyone |
| `give <player> <relic> [force]` | `relichunt.admin.give` | op |
| `create <id>` | `relichunt.admin.create` | op |
| `delete <id> confirm` | `relichunt.admin.delete` | op |
| `editor [id] [set <property> <value>]` | `relichunt.admin.editor` | op |
| `reload` | `relichunt.admin.reload` | op |
| `admin remove <player> <relic\|all>` | `relichunt.admin.manage` | op |
| `admin reset <player> confirm` | `relichunt.admin.manage` | op |
| `admin stats [relic]` | `relichunt.admin.manage` | op |
| `admin container add <relic> [per-player\|global]` / `remove` / `list` | `relichunt.admin.manage` | op |
| `admin location addpoint <id> <relic> [radius] [mode]` | `relichunt.admin.manage` | op |
| `admin location addzone <id> <radius> [chance]` / `remove <id>` / `list` | `relichunt.admin.manage` | op |

`relichunt.discover` also gates all discovery. `relichunt.ability.use` (everyone) gates abilities. A custom
`permission` set on an ability or relic is granted to operators only until your permission plugin gives it out.

## How discovery works

| Method | Trigger |
|---|---|
| Exploration, cave, structure | Walking: at most one roll per interval, after a minimum distance |
| Buried treasure | A listed loot table generates for a player |
| Zones | Moving inside a configured cuboid |
| Coordinates | Walking within a configured radius |
| Containers | Right-clicking a block an admin registered (the block is protected) |
| Search | `/relichunt discover`, on its own cooldown |

A roll first checks the source's chance, then picks a rarity by weight among rarities with an eligible relic,
then a relic of that rarity. Only loaded chunks are inspected for structures, once per chunk (cached). The
server's structure lookup may itself read structure-start data referenced by that chunk.

Relics named in a zone ignore their `sources` list but respect their other conditions. Points ignore discovery
conditions. Containers respect `requires` and `permission`.

## Configuration

| File | Contents |
|---|---|
| `config.yml` | storage, announcements, particle cap, security, ability limits |
| `rarities.yml` | rarity categories, weights, announcements |
| `abilities.yml` | abilities: type, cooldown, duration, conditions, effects, particles, sound |
| `relics.yml` | relic definitions |
| `discoveries.yml` | chances, world filters, zones, points |
| `messages.yml` | all player messages except statistics and menu text (MiniMessage) |
| `gui.yml` | menu titles, materials, undiscovered display mode |

Each file documents its options in comments. A reload with any error is rejected and the old configuration
stays active. At startup, invalid entries are skipped and logged.

New ability *combinations* need only YAML. A new *behaviour* beyond `potion`, `dash`, `ember` and `shadow`
needs Java (`AbilityType` and `AbilityService.perform`).

Custom model data is set as the first float of the item's custom model data component; your resource pack has
to provide the models.

## Editing in game

`/relichunt editor` toggles flags, cycles rarity and ability, changes limits and discovery sources, and takes
the material from your hand. Text is edited by command:

```
/relichunt create moon_idol
/relichunt editor moon_idol set name <silver>Moon Idol
/relichunt editor moon_idol set lore First line|Second line
/relichunt editor moon_idol set discovery.biomes minecraft:plains,minecraft:forest
/relichunt editor moon_idol set enabled true
```

Leave the value empty to remove a property. Edits apply to items issued afterwards.

## Storage

SQLite (`relics.db`) is the default. For MySQL set `storage.type: mysql`. The schema is versioned and migrates
at startup. All database work runs in order on one background thread; only startup waits for it. Ownership
limits and one-time claims are enforced by conditional writes inside transactions.

Switching between SQLite and MySQL does **not** copy data.

## Security model

- Every item carries a relic id and a unique instance id that must exist in the database. Anything else is
  inert (set `security.remove-invalid-items` to delete it).
- Extra copies of an instance are removed from a player's inventory, ender chest and cursor on join, on
  inventory close and on use. A copy held by another online player is removed from whoever is joining or using.
- Cooldowns apply per player and per item, and are stored, so relogging or restarting does not reset them.
- Relics cannot be placed, eaten, dispensed, crafted, smelted, traded to villagers or used in work stations.
- Relics that do not fit in an inventory stay pending until `/relichunt claim`.

## Known limitations

- Copies hidden in chests, shulker boxes or bundles are only caught once they reach a player's inventory.
- `allow-storage: false` still permits the player's own ender chest. `/give`, world editors and other plugins
  can bypass trade rules.
- A non-droppable relic can still drop if it is on the cursor while the inventory is full (to avoid losing it).
- `max-per-player` counts relics issued to a player, not relics they currently carry after trading.
- A relic destroyed in the world still counts towards limits until an admin removes it.
- With several servers on one MySQL database, limits and claims are shared. Cooldowns, and revocations of relics
  a player is carrying, are picked up from other servers only when that player joins.
- A server crash right after delivery can lose the item if the player file was not written.
- While holding a relic you cannot right-click most blocks (containers, doors, buttons, levers and a few
  stations still open) or entities other than villagers.
- Players riding vehicles do not trigger movement discovery.

## Tests

`./gradlew test` covers configuration loading and rejection, relic creation and editing, discovery selection,
ability activation, cooldowns, collection progress, duplicate detection and SQLite persistence. The Bukkit
listeners, GUIs and commands have no automated tests, and MySQL is not covered.

### Suggested in-game checklist

1. Start the server; confirm there are no errors and the seven YAML files appear.
2. `give` yourself each relic, use its ability, relog and confirm the cooldown remains.
3. Try dropping, storing, crafting and placing a bound relic.
4. Copy a relic in creative mode and close the inventory.
5. Fill your inventory, `give` a relic, free a slot and `claim`.
6. Create a container, a point and a zone and claim from each.
7. `admin remove` and `admin reset`, then check the items disappear.
