# Steel: the way from iron to the Nether

Status: draft, waits for the user's approval. Rules that hold after building move to `docs/DESIGN.md`.

**(call)** marks a decision nobody discussed with the user. They can overrule each one.

## Why

Aeolian's path ends at the brick furnace. Up to there, every step is something you do with your hands in the world. After it the normal game takes over: an iron pickaxe opens diamonds, and four iron ingots (bucket, flint and steel) open the Nether. The user wants the time after iron to be harder: "To mine diamond you need steel. To get steel you need iron."

## Goals

- Nobody gets diamonds or into the Nether by their own work without making steel first.
- Making steel is something you do in the world and can get better at: a place, the weather, your hands.
- Every failure shows what went wrong and what would have prevented it.
- Existing worlds go on. No new ores, nothing that only appears in new land. Whoever already has diamond tools or a bucket of lava keeps them.
- Later work on enchanting, redstone and the End can build on it without undoing it.

## Not part of it

- Enchanting, redstone, the End, new rules inside the Nether: the next project after this one (user).
- Horror: a separate mod (user).
- Rust and other upkeep, flooded mines: left out in the conversation.
- **(call)** Steel armour, and new recipes for diamond armour. Diamonds need a steel pickaxe already.

## What would make it a failure

- Waiting at a furnace with nothing to see or decide.
- A gate that opens by luck only.
- A step that needs something from a later step.
- Other mods' recipes that stop working.

## Approaches

| | What | Trade-off |
|---|---|---|
| A | Steel in the brick furnace with bellows, diamonds need it | Quick to build, but only more waiting |
| **B** | **Wind furnace, forging, coal gas, steel before diamonds and lava** | About the size of the iron milestone or bigger. **Chosen by the user on 2026-12-30** |
| C | B plus enchanting, redstone and the End | Several projects, the most likely to clash with other mods. The user wants it after B |

## The path

| Step | Get | How |
|---|---|---|
| 14 | Anvil | Vanilla recipe, 31 iron ingots |
| 15 | Wind furnace | Brick furnace, bricks and iron, with a chimney, on an open and windy place |
| 16 | Raw steel | Iron and charcoal in a sealed clay box, 8 minutes of good wind |
| 17 | Steel | Heat it, hammer it on the anvil, quench it at the right moment |
| 18 | Steel tools, steel bucket | From steel ingots, like the iron ones |
| 19 | Diamonds, lava | Steel pickaxe, steel bucket |
| 20 | Diamond tools, the Nether | Diamonds on a finished steel tool; obsidian by diamond pickaxe or carried lava |

All numbers below are defaults of the `normal` preset. Recipe costs stay in the recipe files.

### Wind furnace

- **Building it:** one crafted block, the hearth, with an opening on one side. **(call)** On top of it stand 3 vanilla brick blocks as the chimney, with air above them.
- **Recipe (call):** a furnace in the middle, bricks and iron ingots around it.
- **Draught** decides everything. It is the strength of the wind plus a bonus for height, and steel needs **0.75**.
  - The wind must blow into the opening: at most 70 degrees off its direction. The usual wind drifts by up to 50 degrees over the year, so a furnace may have to be turned. One that faces the wind of the moment is at most 45 degrees off, and the wind does not leave the 70 within a batch.
  - The 12 blocks in front of the opening must be free. A dune or a snowdrift blocks it like a wall.
  - Height: 0.01 for each block the hearth stands above the average height of the land within 32 blocks, 0.2 at most.
- **What that means** (worked out for 100 seeds): the wind swings between 0.3 and 0.9 in 3.7 days. On flat land it is strong enough a third of the time: about 25 minutes in one go, then a calm of up to 50. On a hill 20 blocks high it is more than half of the time: about 40 minutes, then a calm of up to 33. So a good place is worth looking for, but nobody is locked out.
- **Seeing it:** dull red fire is too weak, orange is nearly enough, white is right. With enough draught, streaks of air are drawn into the opening. An empty hand says how it is doing and names the one thing that is wrong: wind too weak, wrong direction, blocked, too low, no chimney. It also says if the wind is getting stronger or weaker, so you can judge if there is time for a batch.
- **Using it:** click the box and the fuel in, light it with a fire drill or flint and steel. It burns one charcoal or coal a minute.

### Raw steel

- **The box (call):** 4 iron ingots, 4 charcoal and a clay pot fill the crafting grid. Normal iron ingots, not wrought iron, because whoever has an iron pickaxe no longer gets crumbs.
- **8 minutes** of enough draught turn it into 4 raw steel. The box is used up either way.
- If the draught is too weak or the fuel runs out, the batch cools. **60 seconds** of that, all together, and it is over: the 4 iron ingots come back, box and charcoal are gone. Taking the box out early does the same.
- Only time with the land loaded counts. After sleeping, the wind is another one, so sleeping beside a batch is a risk.

### Forging

It is like the glowing iron, with two differences: the place and the quenching.

- Raw steel glows after 40 seconds in the **primitive furnace** over charcoal or coal, one piece at a time.
- It goes on an **anvil**. Stone is too soft: the game says so. Any vanilla anvil will do, and it doesn't wear **(call)**.
- **8 hits** with the rubble hammer. Too slow, and it is cold raw steel again.
- The finished piece comes off yellow-hot and cools for 30 seconds. Its colour and its name change: **yellow-hot, cherry-red, dull**. The name is there for everybody who can't tell the colours apart.
- **Quench it** by clicking water, a water cauldron or a full clay pot. Throwing it in counts too.

| When | Result |
|---|---|
| Yellow-hot, the first 10 seconds | It cracks. 3 iron nuggets are left |
| Cherry-red, 10 to 20 seconds | A steel ingot |
| Dull, or never | It stays soft: raw steel again |

### Steel tools

- Pickaxe, axe, shovel, hoe, sword and spear, with the patterns of the iron ones.
- **(call)** Between iron and diamond: 750 uses, speed 7, damage bonus 2.5, enchantability 12.
- They mine what iron mines, and the pickaxe also diamond ore. Not obsidian.

### Diamonds

- **Only a pickaxe of steel or better** breaks diamond ore. That is a new block tag for the ore, and a pickaxe counts if it is made of steel or could mine obsidian, so tools of other mods fit in.
- With any other tool, the ore stays whole and the game says why. In the normal game it would break and drop nothing, and a diamond would be lost.
- **(call)** Explosions leave diamond ore in place. Otherwise TNT would be the way around steel.
- **Diamond tools** take the recipe of the normal game, but with the finished steel tool in place of the sticks: three diamonds above a steel pickaxe make a diamond pickaxe. Enchantments and the name carry over, wear doesn't. The same for axe, shovel, hoe, sword and spear.
- Everything else made from diamonds stays as it is, also in other mods.
- Netherite upgrades stay as they are.

### Lava and the Nether

- An iron bucket doesn't take lava any more: not by hand, not from a cauldron, not from a dispenser. The game says that it needs a steel bucket.
- **Steel bucket:** 3 steel ingots. It carries water and lava, and comes back empty as a steel bucket. With lava it is furnace fuel like the vanilla one.
- Obsidian still needs a diamond pickaxe. So both ways into the Nether lead through steel.

### Coal gas

First idea: gas deep down, where the diamonds are. But the game has no coal below height 0 and no diamonds above -4. So it is a danger of its own, in the deeper coal seams.

- Coal ore at least **16 blocks below the surface** gives off gas with a chance of **25%** when a player breaks it. Seams near the surface are safe, so the first coal of a new player is too.
- No gas where fresh air is near: the sky or an open space of 600 blocks, at most 16 blocks away on the way through open blocks. So a shaft beside the seam is the lasting solution.
- You hear it hiss. It stays **60 seconds**.
- **Open flames** within 6 blocks light it: torches, candles, campfires, fire, lava. Lanterns, redstone torches and closed furnaces don't. There are **3 seconds** between the hiss and the bang, also when somebody brings a flame later.
- Lit candles between 7 and 12 blocks away burn blue. That is the warning which does no harm.
- The explosion is a bit weaker than a creeper, and unsupported ceilings may follow by the rules that exist.
- Lanterns need iron nuggets, so before iron you keep torches away from a deep seam, or burn charcoal instead. Nothing on the path needs coal.
- Not on Peaceful, like bad air.

## Lucky finds

As everywhere in the mod: chests and villagers may let a lucky player skip steps, unless `luckyFinds` is off. A village smith's chest can hold diamonds and obsidian, and a master toolsmith sells diamond tools. With `luckyFinds = false`, diamonds and obsidian go too.

## Switches

- A new module `steel`. Without it, diamond ore, buckets and the diamond tools follow the normal game again. It needs `earlygame` (primitive furnace, clay pot, hammer) and rests without it.
- `caves` covers the coal gas, with its own switch beside bad air.
- **(call)** If the `wind` module is off, the wind furnace always has enough draught. In a dimension without wind it never has.
- No existing default changes.

## Teaching it

- Advancements: anvil, wind furnace, raw steel, steel, steel pickaxe, diamond, steel bucket, and a cracked piece as a joke.
- A guidebook chapter "Steel" with pictures, and a page about coal gas in the chapter on caves.
- JEI pages for the wind furnace, forging, quenching and coal gas. Recipes show by themselves, the replaced ones must not.
- README, the two download descriptions, `docs/DESIGN.md`, `docs/PROGRESS.md`.

## Misery

It gets everything by merging, with harsher numbers of its own **(call)**: draught 0.8, 12 minutes per batch, 5 seconds for quenching, gas in half of the cases. It must stay possible on a hill of 20 blocks.

## Order of work

Two milestones, each playable and followed by a playtest, as `CLAUDE.md` says.

1. **Milestone 11, steel:** wind furnace, raw steel, forging, tools, diamond ore, diamond tools, advancements.
2. **Milestone 12, fire below:** coal gas, steel bucket and lava, guidebook, JEI, texts, merging into Misery.

Publishing a release is the user's decision after that.

## Checks

- Unit tests without Minecraft: draught from wind, direction, obstacles and height; the three phases of cooling; how much of a year each kind of place has enough wind, for 100 seeds.
- `ProgressionGameTests` learn the new steps: with everything up to iron, no combination of recipes, drops, explosions, buckets, cauldrons and dispensers gives a diamond or moves lava. With steel, both work. The whole way has no step that needs a later one.
- One game test for each rule above, also for: chimney taken away while burning, server restart during a batch, two players at one anvil, a full inventory, module switched off.
- Coal gas: no explosion without a flame, none near fresh air, candle warns before it can ignite, diamond ore survives.
- In a real client: the three colours of the fire and of the steel, the blue candle, one complete way from iron to a diamond pickaxe.
- Performance: draught is worked out once a second per burning furnace, the land around it once a minute, and never by loading land.

## Left to the builder

Names of classes and packages, exact recipes, textures and sounds, particles, the wording of messages, how the bucket rule reaches dispensers. Reuse what the glowing iron, the hearth of the primitive furnace, `Air` and `VanillaOnlyRecipe` already do.
