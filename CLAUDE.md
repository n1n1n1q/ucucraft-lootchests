# UCUCraft Loot Chests agent guide

Standalone Paper plugin (Paper 26.4, Java 25): registered containers refill from `tables.yml` after `respawn ± noise` once looted. See the README for behavior and commands.

- `LootService` owns timing and filling, `ChestRegistry` owns `chests.yml` (wall-clock refill times), `ChestListener` owns looting detection, break and explosion cleanup, and hopper blocking. `Durations`, `Weighted` and `Respawn` are pure and unit-tested.
- Player text lives in `lang/*.yml` and goes through `Lang`; `LangFilesTest` checks that every language has the English keys and placeholders.
- Custom items go into tables as serialized item stacks, so the plugin has no build dependency on UCUCraft Items.
- Build and test with `sh gradlew build`. Gradle 9.6.1 runs on JDK 25. The Minecraft launcher's `java-runtime-epsilon` is a full JDK 25 if no other is installed.

[Plugin conventions](https://github.com/ucucraft/ucucraft-map/blob/main/CONVENTIONS.md) · [Workspace map](https://github.com/ucucraft/ucucraft-map/blob/main/WORKSPACE_MAP.md)

- Known bugs and what is still to test live in [TESTING.md](TESTING.md), one GitHub issue per entry. Add an entry when you find a bug or leave something untested, then run `scripts/sync_issues.py` from ucucraft/.github to open its issue.
