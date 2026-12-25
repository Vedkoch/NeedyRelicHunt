# Architecture

All paths are under `src/main/java/me/ifyouneedme/relichunt/`.

| Package | Responsibility | Needs a server |
|---|---|---|
| `model` | immutable definitions | no |
| `config` | parsing, validation, editing, file access | only `ConfigManager` |
| `storage` | JDBC, migrations, single-thread async wrapper | no |
| `discovery` | selection engine; movement, loot and container triggers | engine: no |
| `ability` | activation rules, cooldowns; effects and listener | rules: no |
| `relic` | item identity, instance registry, delivery, restrictions | registry: no |
| `player` | per-player cache, collection progress | service only |
| `gui` | collection, leaderboard and editor menus | yes |
| `command` | commands, tab completion, admin actions | yes |
| `util` | messages, effects, registry validation | partly |

## Threading

Caches and Bukkit calls stay on the server thread. SQL runs on the database thread. Results return through
`RelicHuntPlugin.whenDone`, in submission order.

## Issuing a relic

1. A trigger selects a relic and calls `DiscoveryService.award`.
2. `RelicStorage.issue` claims the key, reserves global and per-player slots, creates the instance and records
   the discovery in one transaction. Any refusal rolls all of it back.
3. The server thread updates the caches and announces the find.
4. `DeliveryService` hands over the item and marks it delivered; otherwise it stays pending.
