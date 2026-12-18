# UCUCraft Loot Chests

Paper plugin (Paper 26.4 build 61, Java 25) for loot chests that refill from configurable tables. A chest's timer starts when it is looted. The refill comes after

```
delay = respawn + ε,   ε uniform in [−noise, +noise],   delay ≥ min-delay
```

so chests across the map do not all come back at the same moment. Each loot gets a new draw of ε.

## Lifecycle

1. An admin looks at a container and runs `/lootchest set <table>`. The chest is filled now.
2. **Looted**: a player closes the chest after taking anything (`looted-when: take`, the default). Swapping loot for junk counts. With `looted-when: empty`, the chest must be left empty. The timer starts once. Taking more before the refill does not reset it.
3. **Refill** when the delay has passed: leftovers are cleared (`clear-on-refill`) and a fresh draw is placed in random slots. A due chest in a loaded chunk refills on the next check (every `check-interval` seconds). One in an unloaded chunk refills when a player opens it or its chunk is loaded and checked. The plugin never loads chunks.
4. **Destroyed**: breaking or blowing up the registered block deletes the loot chest from `chests.yml`, and its contents drop as usual. If only the other half of a double chest goes, the registered half stays a loot chest.

Timers use wall-clock time and are saved, so server downtime counts toward a refill. Hoppers and hopper minecarts cannot pull from loot chests (`block-hoppers`).

Any container works: chests (a double chest fills as one), barrels, shulker boxes, dispensers and so on.

## Configuration

`config.yml` holds the language and the defaults: `respawn` 30m, `noise` 5m, `min-delay` 1m, `looted-when`, `clear-on-refill`, `check-interval`, `block-hoppers`. Durations are written like `90s`, `30m`, `1h30m` or `2d`.

`tables.yml` holds the loot tables:

```yaml
tables:
  treasure:
    respawn: 2h          # optional: overrides the default for chests on this table
    noise: 30m
    rolls: [2, 4]        # entries drawn, inclusive; by weight, repeats allowed
    entries:
      - {material: GOLD_INGOT, amount: [2, 6], weight: 6}
      - {material: DIAMOND, amount: [1, 2], weight: 2}
  dungeon:
    vanilla: minecraft:chests/simple_dungeon   # vanilla or datapack table, filled before the entries
```

Precedence for respawn and noise: the chest (`/lootchest set <table> <respawn> <noise>`), then the table, then `config.yml`.

To add custom items, hold one and run `/lootchest additem <table> <weight> [min] [max]`. The whole item is saved, including its name, enchantments and plugin data such as the UCUCraft Items `ucucraftitems:item_id` tag, so lockpicks and other custom items drop working. A plain item is saved as `material:`. Saving rewrites `tables.yml` and drops its comments.

## Commands

All are admin commands. Alias `/lc`. Commands that target a chest use the container you look at, within 6 blocks.

| Command | Effect |
|---|---|
| `/lootchest help` | List the commands. Also shown with no arguments |
| `/lootchest set <table> [respawn] [noise]` | Make the container a loot chest (or change its table) and fill it |
| `/lootchest remove` | Stop it being a loot chest; contents stay |
| `/lootchest info` | Table, delay, and time to refill |
| `/lootchest refill` | Refill now |
| `/lootchest list` | All loot chests and their state |
| `/lootchest tables` | Loaded tables |
| `/lootchest additem <table> <weight> [min] [max]` | Add the held item to a table (creates it) |
| `/lootchest reload` | Reload `config.yml`, the language file and `tables.yml` |

## Permissions

| Permission | Default | Grants |
|---|---|---|
| `ucucraft.lootchests.admin` | op | Every `/lootchest` command |

## Messages

Chat replies use the `[Loot]` prefix in yellow (`[Скарби]` in Ukrainian). The plugin sends nothing to the action bar, boss bar or titles, and follows the [plugin conventions](https://github.com/ucucraft/ucucraft-map/blob/main/CONVENTIONS.md) with no exceptions. Text lives in `lang/en.yml` and `lang/uk.yml`; pick one with `language` in `config.yml`. New keys are added to an existing file on startup and edited values are kept. Durations in replies use the same `1h30m` form the commands accept.

## Build

```sh
sh gradlew build   # JDK 25; output build/libs/ucucraft-lootchests-<version>.jar
```

Tests cover the language files, duration parsing, the delay bounds and spread, weighted draws, amount ranges and looting detection. The vanilla loot table fill uses Paper's `LootTable.fillInventory`, which is deprecated but still works on 26.4. The plugin has not yet been run on a live server.
