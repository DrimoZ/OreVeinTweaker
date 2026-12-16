# Ore Vein Tweaker

Control Minecraft's large ore veins - the long ribbons of copper in granite and iron in tuff added in
1.18 - from plain config files: turn them off, resize them, make them richer or poorer, rebuild them
from any block, or add as many new kinds of veins as you want, one small file each. Server-side only.

This page is the full guide. The short version is the
[CurseForge page](https://www.curseforge.com/minecraft/mc-mods/oreveintweaker).

- [Getting started](#getting-started)
- [The config file](#the-config-file)
- [New veins](#new-veins)
- [Recipes](#recipes)
- [Complete examples](#complete-examples)
- [Commands](#commands)
- [Counting what generated](#counting-what-generated)
- [How precise is it?](#how-precise-is-it)
- [Compatibility](#compatibility)
- [Versions and building](#versions-and-building)
- [Permissions](#permissions)

## Getting started

1. Install the mod. On a server, **only on the server**: players join with an unmodded game. In
   singleplayer, put it in your mods folder (the game runs its own server).
2. Start once: the mod writes `config/oreveintweaker-common.toml`.
3. Edit it, save, and **explore new chunks**. The file reloads while the game runs: no restart.

**Only chunks generated after a change are affected.** Explored areas keep their veins, and the
border with new chunks can be visible. Best used on a new world, or as a modpack's default config.

All defaults are vanilla: installing the mod changes nothing until you edit the file.

## The config file

`config/oreveintweaker-common.toml` tunes the two vanilla veins, `[copper]` and `[iron]`, and holds
`[census]` for the [census command](#counting-what-generated). **New veins are not in this file: each
one has its own small file** in `config/oreveintweaker/veins/`, as many as you want (see
[New veins](#new-veins)). For older configs the file also keeps three slots, `[extra_1]` to `[extra_3]`,
that do the same thing; they still work, but a vein file is the way to go. Every option is also explained
inside the files.

The options below are the same everywhere, in the main file and in a vein file:

| Option | Default | What it does |
|---|---|---|
| `enabled` | `true` (`false` for a slot) | `false` = this vein never generates; plain stone or deepslate is left in its place. |
| `size` | `1.0` | Vein volume. `2.0` = about twice (thicker and more frequent), `0.5` = about half, `0` = none. `0` to `4.5`. |
| `ore_amount` | `1.0` | Ore vs filler. `2.0` = twice the ore, `0` = filler only, `5.0` = only ore, no filler. `0` to `5`. |
| `raw_block_amount` | `1.0` | Raw ore blocks among the ore. `5.0` = five times as many, `0` = none, `50` = nearly every ore is a raw block. `0` to `50`. |
| `ore` | vanilla ore | Block used as ore. Any block id, from any mod, or a [palette](#palettes). |
| `raw_block` | vanilla raw block | Block used as raw ore block (a palette works too). |
| `filler` | granite / tuff | Block the ore sits in (a palette works too). |
| `min_y`, `max_y` | none | New veins only: their height range (required in a vein file). |
| `dimensions` | the Overworld | Dimensions the vein generates in, or `["*"]` for every one. [More below](#where-dimensions-and-biomes). |
| `biomes` | every biome | Biomes the vein generates in, by id or `#tag`. |
| `except_biomes` | none | Biomes the vein never generates in, by id or `#tag`. Wins over `biomes`. |

**Order of effects.** `size` decides where veins are. Inside a vein, `ore_amount` decides ore vs
filler, then `raw_block_amount` decides which ore becomes a raw block. Finally the blocks are swapped
for `ore`, `raw_block` and `filler`.

A block id that does not exist (a typo, a mod that is not installed) is left out of its list, and
`/oreveintweaker reload` and the log name it under the vein; a list left with nothing keeps the
vanilla block (stone, for a new vein). A typo in a name never breaks generation. An entry that is not written properly (a weight
that is not a positive number, for example) is different: in a vein file, that whole file is skipped
and `/oreveintweaker reload` tells you why.

## New veins

A new vein is **one small TOML file** in `config/oreveintweaker/veins/`: as many files as you want,
one kind of vein each. Every start writes an `_example.toml` there with every option, explained: copy
it under another name (files starting with `_` are ignored, and this one is rewritten, so it always
matches the installed version). A file takes the options above, and some are required:

| Option | In a vein file |
|---|---|
| `ore` | **required** |
| `filler` | **required** |
| `min_y`, `max_y` | **required**, any range |
| `dimensions`, `biomes`, `except_biomes` | optional: [where it generates](#where-dimensions-and-biomes); the whole Overworld when left out |
| `shape` | optional: `"ribbon"`, `"column"`, `"layer"` or `"mass"`, [below](#shapes); `"ribbon"` when left out |
| `near` | optional: only inside the zones of another vein, [below](#near-another-vein); anywhere when left out |
| `raw_block` | optional; when left out, the raw blocks are made of the `ore` block |
| `size`, `ore_amount`, `raw_block_amount` | optional, `1.0` when left out |
| `enabled` | optional, `true` when left out |
| `ore_deepslate` | optional: the ore in deepslate (a palette works too), below |
| `seed` | optional, the file name when left out: decides the ribbons, below |

An option the mod does not know (a misspelt name) is ignored, and `/oreveintweaker reload` names it
under the vein.

**`ore_deepslate`**: the ore to use in deepslate, the way vanilla does it: always below Y 0, never from
Y 8, a mix in between. Without it, a vein that crosses Y 0 puts its stone ore in the middle of the
deepslate. Only the ore changes: the raw blocks and the filler are the same at every height.

```toml
ore = "minecraft:coal_ore"
ore_deepslate = "minecraft:deepslate_coal_ore"
```

```toml
# config/oreveintweaker/veins/zinc.toml
size = 1.5
ore = "create:zinc_ore*3, minecraft:copper_ore"
raw_block = "create:raw_zinc_block"
filler = "minecraft:calcite"
min_y = -20
max_y = 60
```

- **`/oreveintweaker reload`** (operators) re-reads the folder and the config without a restart. It
  gives one line per vein (copper and iron included) with its settings, the blocks it could not find,
  and every file it had to skip, with the reason; the same report goes to the log at start. A wrong
  file is skipped, never half-applied; files starting with `_` and `enabled = false` are ignored.

  ```
  > /oreveintweaker reload
  2 new veins on, folder: config/oreveintweaker/veins
    copper: size 1, ore x1, raw x1
    iron: off
    gold: Y -60..-10, size 1, ore x1, raw x1
    zinc: Y -20..60, size 1.5, ore x1, raw x1
      not in this game, left out: create:zinc_ore, create:raw_zinc_block (a list with nothing left uses minecraft:stone)
  ```
- **Any height**: `min_y` and `max_y` can be as far apart as you want. Veins thin out over the 20 blocks
  at each end, like vanilla ones.
- **Never on top of the ground**: a vein that reaches the surface stops just under the grass, sand or
  sea floor; hills and mountains keep their veins inside. Measured on a vein set to Y 0..200: 98% of its
  blocks kept, and 93% fewer blocks left in the open. The rest were opened later by a cave, a ravine or
  a lake, as these open the stone around them; cave walls and floors deeper down are unchanged.
- **Any dimension**: `dimensions = ["minecraft:the_nether", "minecraft:the_end"]`, or `["*"]` for every
  one. Left out, a vein goes where vanilla makes its large veins, the Overworld, as before this option
  existed. In the Nether a vein is in the netherrack, in the End in the end stone, in a modded dimension
  in its own base block: never in lava, water or air. A dimension id that does not exist (a mod not
  installed) never matches, and the log says so at start. Dimensions without a normal terrain generator
  (superflat, void, some mods' own generators) get nothing. Biomes narrow it further: see
  [Where: dimensions and biomes](#where-dimensions-and-biomes).
- They are built by vanilla's own vein algorithm, with their own ribbons: they do not follow the
  copper or iron veins. `size = 1` gives about as much vein as one vanilla type: they read the vein
  noises at the heights of iron's veins, where measured over a large area they come out at about four
  fifths of copper's volume and the same as iron's (see [How precise is it?](#how-precise-is-it)).
- **The seed decides the ribbons**: `seed = "zinc"`, or the file name when it is left out. A vein keeps
  its shape and its rolls whatever the other files are, so adding or removing a file never moves the
  others. To rename a file without changing its vein, set `seed` to the old name; to try other ribbons,
  change the seed (for the chunks generated afterwards). Two veins with the same seed lie on top of each
  other, and the reload report says so.
- Where a new vein crosses a vanilla one, the vanilla vein wins. Where two new veins meet, a vein with
  [`near`](#near-another-vein) wins, then the config's slots, then the files in alphabetical order.
- Each vein costs generation time: measured on 1.20.1, about **1-2% per vein** at 50 to 60 blocks of
  height. Past 16 veins the log says so. A dimension that no vein names costs nothing.

### Shapes

```toml
shape = "column"
```

| Shape | What you get |
|---|---|
| `ribbon` (default) | vanilla's: thin ribbons winding through a wide zone |
| `column` | the same ribbons stood upright: pillars, 3x taller and 2x thinner |
| `layer` | the same ribbons laid flat: wide sheets, 3x wider and 2x flatter |
| `mass` | no ribbons: the zone itself filled, as solid blobs, like a deposit |

**`size` means the same for every shape**: at the same size, they all place about as many blocks.
`column` and `layer` read the noises stretched, which moves where the values are but not how often
they occur. A vanilla vein fills only 2.6% of its zone (its ribbons, with holes), while a `mass` fills
all of it, so a mass's zone is made smaller to match: at `size = 1` you get fewer, smaller blobs, but
solid ones. Measured with the real algorithm at 3 million points per vein, against `ribbon` at the same
size: `column` +2%, `layer` +3%, `mass` -3% at size 1 and -6% at sizes 0.5 and 2. A mass loses a
little more to the 20 blocks where every vein thins out at its ends, so the shorter its height range,
the further below. Below `size = 0.4`, a mass reaches the end of the measured table and stays a
little bigger than asked.

A tall `column` needs a tall height range to show: in 40 blocks of height, a pillar is cut by the
thinning at both ends. A `layer` reads best with `min_y`/`max_y` 30 to 60 blocks apart.

### Near another vein

```toml
# config/oreveintweaker/veins/anthracite.toml: anthracite only where there is coal
near = "coal"        # another vein file's name (without .toml), or "copper" / "iron" for vanilla's
ore = "mymod:anthracite_ore"
filler = "minecraft:basalt"
min_y = -20
max_y = 30
```

The vein only generates inside the **zones** of the other one: the parts of the world where that vein
can be, the ribbons and the stone between them. The two mix, as anthracite mixes into coal.

- **It keeps everything else of its own**: ribbons, shape, blocks, `size`, heights and biomes. `near`
  only removes it from outside the other vein's zones, so it places fewer blocks than its `size`
  alone says: measured, a size 1 vein near a size 1 vein keeps about a tenth of its blocks, near a
  size 4.5 vein about two fifths. For more of it, raise its `size`; to spread it further, raise the
  other vein's.
- **Where the two overlap, the `near` vein wins** the block, so it is never hidden by the vein it
  follows.
- **The other vein's limits count**: its heights, its dimensions and its biomes. Near `copper`, a vein
  only appears from Y 0 to 50, near `iron` from Y -60 to -8: the heights of their large veins.
- **One level only**: the other vein must not have a `near` of its own. A vein near itself, near a
  vein that is off or missing, or with no height in common with it, never generates, and
  `/oreveintweaker reload` says why:
  ```
    anthracite: Y -20..30, near coal, size 1, ore x1, raw x1
      near coal: no vein of that name is on, so it never generates
  ```
- It reads the noises, never the blocks already placed: a chunk does not depend on its neighbours, and
  the result is the same whatever order chunks generate in.

Measured on a fresh world, with a twin vein sharing its seed but without `near`: of the blocks the
twin's ribbons hold, 41% were inside the zones of a size 4.5 master and went to the `near` vein, the
rest stayed with the twin, as the algorithm predicts (42%).

### Where: dimensions and biomes

Three options, for every vein, copper and iron included:

```toml
dimensions = ["minecraft:overworld", "minecraft:the_nether"]   # or ["*"] for every dimension
biomes = ["#minecraft:is_mountain", "minecraft:meadow"]         # ids or #tags
except_biomes = ["minecraft:deep_dark"]                         # wins over biomes
```

- **Left out** (or `[]` in the main config file), there is no limit: a new vein goes in the whole
  Overworld, as before these options existed.
- **A tag** covers every biome of a kind, modded ones included when the mod tags them:
  `#minecraft:is_badlands`, `#forge:is_desert` on Forge, `#c:is_desert` on NeoForge.
- **The biome is the one at the block**, the one F3 shows when you stand there. Underground that is
  often a cave biome (`dripstone_caves`, `lush_caves`, `deep_dark`), not the biome on the surface
  above. Biomes are stored on a grid of 4 blocks, so the edge of a vein that stops at a biome steps
  by 4 blocks.
- **Copper and iron**: their large veins only exist where vanilla makes them (the Overworld, or a
  dimension a datapack gives them), so for them `dimensions` can only narrow that down, and `biomes`
  removes the vein from the biomes it does not list.
- **A name that this world does not have** (a typo, a mod not installed) never matches. Biomes and
  dimensions are only known once a world is loaded, so the check runs at server start (in the log)
  and on `/oreveintweaker reload` (in the chat):
  ```
    gems: not in this world, never matches: biome minecraft:desrt
  ```

Measured on a fresh world: a vein limited to `minecraft:plains` was found only in plains, one with
`except_biomes = ["minecraft:plains"]` everywhere but plains, and copper with the same exception
never in plains.

### The three slots in the config file

`[extra_1]`, `[extra_2]` and `[extra_3]` in `config/oreveintweaker-common.toml` are the same thing
inside the main file: the options above plus `min_y` and `max_y`, off by default, no more than three.
They are kept so that existing configs keep working, and take `dimensions` and the biomes like copper
and iron, but **only vein files get the other newer options** (`seed`, `ore_deepslate`),
and the reload report says so next to a slot that is on. For anything new, use a vein file: no limit,
and one file per vein is easier to read and to share. The slots come filled with examples, so turning
one on is a single line:

| Slot | Ore | Filler | Height |
|---|---|---|---|
| `extra_1` | deepslate gold ore | smooth basalt | Y -60 to -10 |
| `extra_2` | coal ore | andesite | Y 0 to 60 |
| `extra_3` | deepslate redstone ore | calcite | Y -60 to -20 |

### Palettes

`ore`, `raw_block` and `filler` can list several blocks, with a weight after `*` (1 when left out):
`"create:zinc_ore*3, minecraft:copper_ore"` is three zinc for one copper. It works in the config file
and in vein files, and a single block behaves exactly as before.

## Recipes

Copy the part you need into `config/oreveintweaker-common.toml`, leave the other lines as they are. The
recipes that add a vein are a file of their own, with its path in the first line.

**No large veins at all**
```toml
[copper]
    enabled = false
[iron]
    enabled = false
```

**Rarer but richer iron** - fewer veins, each one worth finding.
```toml
[iron]
    size = 0.5
    ore_amount = 2.0
```

**Huge copper veins** for a building or tech pack.
```toml
[copper]
    size = 3.0
```

**Decorative only** - the granite and tuff ribbons stay, the ore goes.
```toml
[copper]
    ore_amount = 0.0
[iron]
    ore_amount = 0.0
```

**Copper veins become zinc veins** (Create)
```toml
[copper]
    ore = "create:zinc_ore"
    raw_block = "create:raw_zinc_block"
```

**Gold veins, on top of iron** - a new file, at iron's heights.
```toml
# config/oreveintweaker/veins/gold.toml
ore = "minecraft:deepslate_gold_ore"
raw_block = "minecraft:raw_gold_block"
filler = "minecraft:smooth_basalt"
min_y = -60
max_y = -10
```

**Zinc veins next to copper** (Create) - a new file, at copper's heights.
```toml
# config/oreveintweaker/veins/zinc.toml
ore = "create:zinc_ore"
raw_block = "create:raw_zinc_block"
filler = "minecraft:calcite"
min_y = 0
max_y = 60
```

## Complete examples

Four complete setups, one per kind of modpack. The parts for `[copper]` and `[iron]` go in the matching
section of `config/oreveintweaker-common.toml`, in place of the same key; anything you do not paste
stays as it is. A new vein is a file of its own, named in the first line.

**⚔️ Expert pack - rare veins, each one a jackpot**
```toml
[copper]
    size = 0.5              # half as many copper veins...
    ore_amount = 2.0        # ...with twice the ore inside
    raw_block_amount = 3.0  # and three times the raw blocks
[iron]
    size = 0.4
    ore_amount = 2.5
    raw_block_amount = 3.0
```

**⚙️ Create pack - zinc gets its own veins**
```toml
# config/oreveintweaker/veins/zinc.toml
# Copper and iron stay vanilla. Zinc veins run in calcite, through the copper heights.
size = 0.8                          # a bit rarer than copper
ore = "create:zinc_ore"
raw_block = "create:raw_zinc_block"
filler = "minecraft:calcite"
min_y = 0
max_y = 70
```

**💰 Gold rush - the deep is gold and redstone**
```toml
# config/oreveintweaker-common.toml
# The iron veins become gold veins, a little poorer since gold is precious...
[iron]
    ore = "minecraft:deepslate_gold_ore"
    raw_block = "minecraft:raw_gold_block"
    ore_amount = 0.6
```
```toml
# config/oreveintweaker/veins/deep_redstone.toml
# ...and redstone veins in calcite join them, deep down.
ore = "minecraft:deepslate_redstone_ore"
raw_block = "minecraft:redstone_block"
filler = "minecraft:calcite"
min_y = -60
max_y = -20
```

**🏛️ Builder pack - huge stone bands, no free ore**
```toml
# config/oreveintweaker-common.toml
# The veins stay as wide decorative ribbons of granite and tuff...
[copper]
    size = 2.5
    ore_amount = 0.0
[iron]
    size = 2.5
    ore_amount = 0.0
```
```toml
# config/oreveintweaker/veins/dripstone.toml
# ...and a third kind of ribbon, in dripstone. The ore is required but never appears: ore_amount is 0.
size = 2.0
ore_amount = 0.0
ore = "minecraft:coal_ore"
filler = "minecraft:dripstone_block"
min_y = 0
max_y = 60
```

## Commands

All of them are for operators (permission level 2), and none of them is needed to play: the mod works
from its config files alone.

| Command | What it does |
|---|---|
| `/oreveintweaker reload` | re-reads the config and the [vein files](#as-many-veins-as-you-want), reports every vein (settings, blocks not found) and any file it skipped, with the reason |
| `/oreveintweaker census ...` | counts the ores around you: [a short summary, one ore, a web page](#counting-what-generated) |
| `/oreveintweaker strip ...` | clears everything but the ores around you, or just the blocks you name, [to see the veins](#seeing-only-the-ores) |

## Counting what generated

`/oreveintweaker census [radius]` (operators, permission level 2) tells you how much ore the world
actually holds around you, to check a config or compare two of them. A modded pack has dozens of
ores, so the chat only gives a **summary**, and everything else is one click or one command away:

```
> /oreveintweaker census 4
Census overworld: 81/81 chunks, 41 ores, 56,373 (696/chunk)
  ████████ 28.1% copper_ore  15,822
  █████░░░ 19.1% coal_ore  10,788
  █████░░░ 18.9% iron_ore  10,667
  █░░░░░░░  5.0% lapis_ore  2,801
  █░░░░░░░  4.7% redstone_ore  2,659
  [all 41 ores] [mods] [heights] [export]
```

(A test world where 34 extra blocks are tagged as ores, to stand in for a pack. In game each ore's bar
has its own colour, the name is white and the figures grey, and the bracketed words are buttons.) The
bar is drawn against the most common ore; the figure beside it is the real share of all ores. With
several mods, a line `mods: minecraft 64%, create 13%, ...` sits above the buttons.

| Command | What it shows |
|---|---|
| `census [radius]` | the summary above: the five most common ores, the mods, buttons |
| `census list [page] [radius]` | every ore, 8 per page, then the other counted blocks (raw, storage) |
| `census mod [radius]` | the share of each mod's ores |
| `census y [radius]` | by slabs of 64 blocks of height, each with its three main ores |
| `census ore [radius] <name>` | one ore: its count, a profile by height, where half of it lies |
| `census [radius] export` | a web page and CSV files, below |
| `census save <name>` / `census diff <name>` | compare two configs, below |

Clicking an ore's name in the chat runs `census ore` for it. `<name>` is the id with or without the
mod (`zinc_ore`, `create:zinc_ore`) or part of it (`zinc`); if several match, they are listed to click,
with their combined total and share (`census ore bituminous` adds up every stone it comes in). The
exported page does the same: whatever you type in its search box, the line under it gives the total.

```
> /oreveintweaker census y 4
  Y 64 to 127: 5,867  coal 77%, copper 20%, iron 3.1%
  Y 0 to 63: 29,383  copper 47%, coal 21%, iron 16%
  Y -64 to -1: 21,123  iron 27%, redstone 11%, gold 7.8%

> /oreveintweaker census ore 4 copper_ore
  copper_ore: 15,822 blocks, 195/chunk, 28% of ores
  Y -64 ···▂▃█▇█▃▂··· 319  (a mark = 16 blocks)
  Half of it between Y 16 and 47
```

- The **radius** is in chunks (default 8 = 128 blocks, up to 32), around your position, in your
  current dimension: run it in the Nether and it counts the Nether (quartz, gold, ancient debris), in
  the End it tells you there is no ore. A saved count remembers its dimension, and `diff` refuses to
  compare it with another one.
- It counts the blocks in the world, not what a generator placed: ores of every mod are included (it
  finds them by the `forge:ores` tag), deepslate variants are merged with the stone ones, and it cannot
  tell a vein's ore from a normal one.
- It only reads **loaded** chunks and never generates any: the first line says how many it covered.
  Fly around, or stand in the middle of a pregenerated area, for a bigger sample.
- `[census] blocks` in the config adds any other block to the count, for example
  `["minecraft:andesite", "minecraft:tuff"]` to see how much of your stone is that.
- Percentages are shares of the ores only (extra blocks and raw blocks show counts).

**Export.** `/oreveintweaker census [radius] export` prints the summary and writes to
`config/oreveintweaker/census/` (on the server, for a dedicated one):

- `census-...html`: **the whole picture in one page**, which opens in any browser and needs nothing
  else. A table of every ore (sortable, searchable, filtered by mod) with its count, per-chunk figure,
  share, peak height and a height profile in each row; click a row for the exact count at each Y and a
  map of the chunks. A link ends with `#zinc_ore` to open on one ore. This is the tool for a pack with
  dozens of ores.
  **Groups, without a command.** One ore often comes in several blocks (a dense variant, one per stone:
  `..._bituminous_stone`, `..._bituminous_chert`...), so its real share is the sum. The **All ores /
  Grouped** switch swaps the table between the full list and one row per group (click a group for its
  profile and its members). Two kinds of group:
  - **By tag, automatic**: ores that share the tag `#c:ores/<name>` (`#forge:ores/<name>` on Forge) are one
    group, so `coal_ore` and a mod's dense coal ore become **Coal**. The tag is the pack author's own
    statement that they are the same ore. Ores with no such tag stay on their own row.
  - **Yours**: type `bituminous` in the search box (the line under it already gives the total of every
    match), click **Group these ores** and name the group. They are kept in your browser, and the **x**
    on a group removes it. Yours take priority over the tags.
  The page and the chat are in English, French, Spanish, German, Portuguese, Russian and Chinese: the
  page follows your browser (`?lang=fr` forces one), the chat follows the language of the game.
- `...-by-height.csv`: one row per block height Y, one column per block, **exact to the block**. Ready
  for a chart.
- `...-by-chunk.csv`: `chunk_x,chunk_z,block,count`, one row per block per chunk: the generation works
  chunk by chunk, so this is the table for spreading, averages and outliers in a spreadsheet.
- `...-info.txt`: what the files are about (dimension, seed, centre chunk, radius, chunks counted, date),
  so they still make sense weeks later.

The chat gives buttons to copy the page's path and the by-height table to the clipboard of whoever
clicks them, which works on a dedicated server too.

**Comparing two configs.** `/oreveintweaker census save <name> [radius]` keeps the current per-chunk
counts under a name (in `config/oreveintweaker/census/`); after changing the config and exploring
new chunks, `/oreveintweaker census diff <name> [radius]` compares what is around you now with it.
Only what changed is listed, the biggest change first (at most 7 lines; the rest is counted in a
line, as is what did not move):

```
> /oreveintweaker census diff vanilla 7
Compared with "vanilla" (225 chunks then), per chunk:
  coal_ore  158.0 -> 108.4  -31%
  copper_ore  115.9 -> 90.9  -22%
  iron_ore  71.1 -> 78.1  +10%
  amethyst_block  9.0 -> 14.7  +64%
```

It compares per chunk, so the two areas need not be the same size, but they should be far apart
enough to be new chunks and big enough to average out the terrain: a different spot of the same world
easily differs by 10-30% on its own (the example above is two spots 640 blocks apart). Use a radius of
10 or more, and read changes under about 15% as noise. Green is more, red is fewer.

### Seeing only the ores

`/oreveintweaker strip [radius] [min_y max_y]` (operators) clears everything around you except ores, raw
and storage blocks, and bedrock: the veins are left floating, easy to see and to screenshot. It is
meant for a throwaway test world:

- **It cannot be undone**, and it takes anything built in the range with it.
- The radius is in chunks, 0 to 16 (default 2). The height range defaults to the whole height of the
  world; both ends are set in `[strip]` and can be given for one run. The end message and `strip list`
  give the range actually cleared in your dimension.
- It works a few chunks per tick, so the server keeps running: a progress bar (percentage, blocks removed,
  time left) is on the action bar, and `/oreveintweaker strip cancel` stops it.

**What goes and what stays.** Two lists in the `[strip]` section of the config, which the commands edit
for you. A block in `remove` always goes, even an ore; one in `keep` always stays; then the built-in rules
(`keep_ores`, `keep_storage_blocks`, `keep_bedrock`); everything else goes. Entries are block ids from any
mod, or `#tags` (`#forge:ores/gold`).

| Command | What it does |
|---|---|
| `strip only [radius [min_y max_y]] <blocks>` | removes **only** those blocks, once, ores included; the rest is left alone. This is how you clear the limestone once you are done with it: `strip only 8 limestone` |
| `strip keep add [<blocks>]`, `strip keep del [<blocks>]` | edits the `keep` list |
| `strip remove add [<blocks>]`, `strip remove del [<blocks>]` | edits the `remove` list |
| `strip keep list`, `strip remove list`, `strip list` | shows the lists (click an `[x]` to take an entry off) and the other settings |
| `strip keep clear`, `strip remove clear` | empties a list |
| `strip cancel` | stops the run |

`<blocks>` is one of: `target` (the block you look at, the default when left out), `hand` (both hands),
`hotbar`, `inventory`, a block id (the mod name may be left out if only one block has that name) or a
`#tag`. The id and tag suggestions come from the game. Only blocks count: a pickaxe in your hotbar is
ignored.

**Two keys**, for players who also install the mod on their client: *Strip: remove the block in
sight* and *Strip: keep the block in sight*, in Options > Controls under Ore Vein Tweaker, **unbound**
until you pick a key. They type `strip remove add` / `strip keep add` for you, so they need what the
command needs: the mod on the server and operator rights. Without either, the key says so on the action
bar instead of "Unknown command". The server stays the one that decides: the keys send nothing the chat
could not.

## How precise is it?

The multipliers were calibrated against measurements of vanilla generation, then checked in game, in
two ways:

- the **volume** of the vein region, which `size` is calibrated on: the mod logs it at every world
  load (`vein volume vs vanilla with the current config: copper x1.95`);
- the **blocks placed**, counted with the development build's `/veins` over 576 fresh chunks (24 x 24)
  of one world, the same terrain for every row (copper and iron veins together).

| Setting | Volume (log) | Blocks placed |
|---|---|---|
| `size = 0.5` | x0.51 | x0.46 |
| `size = 2` | x1.95 | x2.00 |
| `size = 3` | x2.92 | x2.97 |
| `size = 4.5` | x4.33 | x4.49 |
| `ore_amount = 2` | | x1.86 the ore |
| `raw_block_amount = 5` | | x4.55 the raw blocks |
| new vein, `size = 1` | x1.00 vanilla copper (noise sample, all heights) | see below |

Measured on 1.20.1. On 26.1 the volume figures are the same, and the blocks placed come out at x1.88
for `size = 2` and x4.26 for `size = 4.5`: its terrain has fewer veins to begin with, so the blocks
counted differ even though the mod's calibration is identical. Read the rows as "about": another seed
moves them by a few percent (the raw blocks are rare, a few hundred over the whole sample). Bigger
veins are also slightly richer at their core, as vanilla ones are: that is how the generator works.

**Counts in one area say little on their own.** Veins are long ribbons, so a 16 x 16 chunk area holds
only a few of them: over six such areas of one world, vanilla copper veins went from 1 to 53,818 blocks,
and a new vein's blocks, against copper's, from x0.22 to x25 (x0.32 over the six together). That is why
every row above compares a setting with the default on the **same** terrain. It is also why a new vein
counted over a single small area can look several times thinner than copper without being so: measured
on the noise itself, over 300,000 points, a new vein at `size = 1` comes out at x0.80 of copper's
volume and x1.01 of iron's, because it reads the noise at iron's heights, where it is a little weaker
than at copper's.

## Compatibility

- **Terrain mods** (Terralith, Tectonic and others): the mod changes no worldgen file, so there is
  nothing to conflict with. It applies to whatever veins the world's generator produces. If a mod or
  datapack turns large veins off entirely, there is nothing left to tweak.
- **Other dimensions**: vanilla only generates large veins in the Overworld, so `[copper]` and `[iron]`
  only act there (or where a datapack enables them); their own `dimensions` can only narrow that down.
  New veins go in any dimension their `dimensions` option names, including modded ones, as long as it
  has a normal terrain generator.
- **Modded biomes** work by id or through their tags (`biomes = ["#forge:is_desert"]`), as long as the
  biome mod places them with the game's own biome system, as Terralith and Biomes O' Plenty do.
- **Mods that replace the vein generator**, such as Dynamic Ore Veins, change the same thing in a
  different way: use one or the other.
- **Normal ore** is untouched: only the large veins are affected.

## Versions and building

| Branch | Minecraft | Loader | Java |
|---|---|---|---|
| `1.20.1` | 1.20.1 | Forge 47.2+ | 17 |
| `1.21.1` | 1.21.1 | NeoForge 21.1.252+ | 21 |
| `26.1` / `main` | 26.1.2 | NeoForge 26.1.2.112+ | 25 |

All versions have the same features. Build: `gradlew build`. The logo is generated:
`java tools/GenerateLogo.java`.

## Permissions

**Modpacks: yes.** No permission needed, no message required, public or private, monetised or not,
on any platform or launcher. If you are reading this to find out whether you may include
Ore Vein Tweaker, the answer is yes and you can stop reading.

**Credit** is appreciated and never required.

**Forks and addons: yes**, under the MIT terms. Please do not publish a fork under the name
*Ore Vein Tweaker* — the name is not covered by the licence, and two projects sharing one name only
confuses the people trying to work out which one broke.

**Assets** — artwork, icons, logo — are the one exception: redistribute them with the project
freely, but do not lift them into another project. See [LICENSE-ASSETS](LICENSE-ASSETS).

**Contributions** are accepted under the same terms as the rest of the repository.
