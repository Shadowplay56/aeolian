# Aeolian

NeoForge mod for Minecraft 26.1.2 (Java 25). The rules are in `docs/DESIGN.md`, the state of the work in `docs/PROGRESS.md`.

**Current milestone: 2 (dunes) is built and waits for the user's playtest and go/no-go. Next: 3 (early game).**

## Commands

- `./gradlew build` compiles, runs the unit tests and writes the jar to `build/libs`
- `./gradlew test` unit tests only
- `./gradlew runGameTestServer` in-game tests, then exits; fails if one fails
- `./gradlew runClient` / `./gradlew runServer` play it (the server asks you to accept Mojang's EULA in `run/eula.txt` first)

## How to work

1. Milestones in order. Each must build, pass its tests and be playable. Commit at the end of each.
2. After each milestone, stop and give the user a short playtest list: what to do in-game, which commands, what they should see. Say which existing config defaults changed, because old config files keep the old values. Continue when they reply.
3. If a rule in the design doesn't work, don't silently drop or fake it. Say what failed, propose the smallest change and record it in `docs/DESIGN.md`.
4. Settle small details yourself and note them. Ask only when the answer changes the architecture or the feel of the game.
5. Say plainly which checks ran and which only the user can do. Compiled is not tested.

## Conventions

- Few simple rules, visible consequences.
- Check names and signatures in the real sources, not from memory: `build/moddev/artifacts/minecraft-patched-*-sources.jar` (after the first build).
- All simulation is server-side. World changes go through `AeolianServer.scheduler()` in small steps, and work reads what it owes from the world, so merged or repeated jobs are safe.
- Temperature only from `Climate`, wind only from `WorldState.wind`, "is this a build?" only from `PlacedBlocks.isBuilt`. Code that puts a natural block somewhere calls `PlacedBlocks.clear`.
- Every balance number goes into `AeolianConfig.Preset`. Never hardcode one.
- `Season`, `Wind` and `WorkScheduler` have no Minecraft imports, so plain unit tests can run them. The drift solver has its own source set, `src/drift`, without Minecraft on its classpath; `SandField` connects it to the world.
- Wind moves sand one block at a time from one column to another. Whatever changes the ground must keep that exact, so run the dune game tests after touching `SandField` or `PlacedBlocks`.
- Mixins only when there is no hook; list each with its reason in `docs/MIXINS.md` (none so far). List placeholder textures in `docs/ASSETS.md` (none so far).
- Write everything from scratch. No code or assets from Serene Seasons, Tough As Nails, GPL/LGPL mods or Better Than Wolves.
