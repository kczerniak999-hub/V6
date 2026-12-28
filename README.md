# Lives + Weapons (Minecraft 1.21.11)

Build (needs JDK 21, Gradle 9.2+, internet): `gradle build`
- Mod:    fabric/build/libs/fabric.jar -> mods/ folder, with Fabric API

For dedicated servers. Players can join with a normal client.

- 3 lives. Lost hearts turn dark gray above the hotbar. 0 lives = ban.
- `/pardon <name>` unbans; they return with 3 lives.
- Ops get weapons with `/lw rift|storm|frost|vampire|codex|katana|cleave|scythe`
  - Rift Rod (no cooldown): punch a player to mark them, right-click to swap. No mark: swaps with any entity you look at (up to your render distance).
  - Storm Blade (8s): lightning. Frost Axe (6s): slowness. Vampire Fang (8s): regeneration.

- Ops: `/lives set <player> <0-3>` (0 bans)
