# Changelog

## 1.6.0

Everything here is for vein files. Existing files generate exactly the same blocks as before, but in bedrock.

- **Free sizes.** `size` goes up to 100, and `frequency` x `size` is no longer refused above 4.5: past
  that, the ribbons get thicker while the veins stay apart. When all the rock is taken, the reload
  report says so.
- **Shapes of your own**, as files in `config/oreveintweaker/shapes/`, re-read by `/oreveintweaker reload`:
  `stretch`, `thickness`, `fill`, `hollow`, `holes` and `fade`. A file named `column` changes the column. A
  vein can also change any of these values for itself.
- **`ore_percent` and `raw_percent`**: what the vein is made of, in plain percentages, the filler being the
  rest. `ore_layout` puts the ore as vanilla does, evenly, or all in the `"core"`. `ore_amount` still
  works, and the report now says when it makes a vein all ore, whose filler never shows.
- **The ore block of each rock**: `match_rock = true` finds the ore's own block for the rock it is in
  (`marble_tin_ore` in marble), by the names and tags of any mod's blocks; `ore_by_rock` gives the others by
  hand; `rocks` and `except_rocks` choose the rocks. These veins are placed after the rock layers of
  other mods and vanilla's pockets of granite, andesite and tuff. The report lists what was found.
- **`filler` can be left out**: the rock around the ore stays what it is.
- **Fixed: new veins made holes in the bedrock**, in the floor and roof of the Nether and at the bottom of the
  Overworld. They now stop 5 blocks before the first and last layers.
- **`_example.toml`**: the options that restrict a vein (biomes, dimensions, `near`) are commented out, so a
  copy of it no longer generates in a few biomes only.
- **Fixed: one unwritable `_example.toml` turned every vein file off**, in a read-only config folder for example.
- **Fixed on Minecraft 26.1**: `census y` cut its slabs 16 blocks too low and `census ore` missed the top 16 blocks,
  and in the Nether and the End new veins left out the blocks with air above them, unlike on the other versions.
- **Fixed in the commands**: `census diff` with a damaged saved file ended in an error, `census export` failed in
  a dimension with a `/` in its id, and `strip` announced "~0 s" left at its start and wrote its numbers in the
  format of the server's system.
- **New veins cost 3.6 times less to generate**, for the same blocks: about 1% of chunk generation time per
  50 blocks of height, against 3% in 1.5.0. (The 1 to 2% per vein given until now dated from 1.2.0 and was
  too low.) The mod now rules out whole cubes where a vein cannot be, instead of reading every block.

## 1.5.0

- **`frequency`, in vein files: how many veins, apart from how big.** `size` is now the size of each
  vein, `frequency` how many there are (0.1 to 100); the blocks are `frequency` x `size` times vanilla
  copper's, still at most 4.5. Left out, a vein is unchanged. The reload report gives each vein's count
  in plain numbers, to balance them against each other: veins per 10 x 10 chunks, ore per chunk, blocks
  per vein (estimates, within about 20%).
- **An empty option in a vein file no longer drops the vein**: `near = ""`, `biomes = []`, `seed = ""` and
  the like now mean the option is left out, instead of an error that skipped the whole file.

## 1.4.0

- **The guide moved to the [GitHub wiki](https://github.com/DrimoZ/OreVeinTweaker/wiki)**: every option,
  recipe and measurement, with a page per subject and pictures of the shapes. The README is now short.
- **`strip` clears the whole height of the world by default.** `[strip] max_y` used to be 64, so dirt
  and grass added to the `remove` list were never cleared. **An existing config keeps 64**: set
  `max_y = 2031` (cut to the top of the world) to get the new default.
- The end message and `strip list` give the Y range actually cleared in your dimension.
- **`/oreveintweaker reload` reports every vein**: copper, iron, the slots and each file, with its
  settings, and the blocks it could not find (a typo, a mod not installed), which used to show only
  in the log. The same report goes to the log at start, once (it was printed twice).
- **`_example.toml` is rewritten at every start**, so it always lists the options of the installed
  version (it was only written once, when the folder was created).
- **`ore_deepslate`** in vein files: the ore to use in deepslate, as vanilla does (below Y 0, a mix up
  to Y 8). A vein crossing Y 0 no longer puts stone ore in the middle of the deepslate.
- **`seed`** in vein files: the ribbons came from the file name, so renaming a file changed its vein.
  Left out, the seed is the file name: existing files generate exactly as before.
- **New veins in any dimension**: `dimensions = ["minecraft:the_nether"]` in a vein file, or `["*"]`.
  Left out, a vein stays in the Overworld as before. Checked in the Nether (in the netherrack), the
  End (in the end stone) and the Overworld, each vein only where it is listed.
- **Biomes**: `biomes = ["#minecraft:is_mountain"]` and `except_biomes = ["minecraft:deep_dark"]`, ids or
  tags, for every vein: vein files, `[copper]`, `[iron]` and the slots. Copper and iron also take
  `dimensions` (it can only narrow down where vanilla makes them).
- **`shape`** in vein files: `"column"` (pillars), `"layer"` (flat sheets), `"mass"` (solid blobs, no
  ribbons) or `"ribbon"`, vanilla's and the default. `size` means the same for all of them: measured,
  within 3% of a ribbon vein's blocks for column and layer, 3 to 6% under for mass.
- **`near`** in vein files: `near = "coal"` makes a vein generate only inside the zones of another vein
  file, or of vanilla's `"copper"` or `"iron"`, so the two mix (anthracite in coal). It keeps its own
  ribbons, shape, blocks and size; where the two overlap, it wins. One level only: a vein near itself,
  near a vein that is off or missing, near a vein that has its own `near`, or with no height in
  common, never generates, and the reload report says why.
- **Two strip keys** (client, optional, unbound by default): add the block in sight to strip's `remove`
  or `keep` list. They type the command, so the server still checks operator rights; on a server
  without the mod they say so instead of "Unknown command". Names in the 7 languages of the mod.
- A dimension or biome name that the world does not have is reported at server start and by
  `/oreveintweaker reload`, instead of silently never matching.
- **New veins no longer stick out of the ground.** A vein reaching the surface left blocks of it on top
  of the sand or grass, which only cover stone. Near the surface a vein block is no longer placed where
  the block above is air or water: 93% fewer exposed blocks, 98% of the vein kept.
- **No more height limit**: a vein can span any `min_y..max_y` (it was cut to 110 blocks). A file whose
  `max_y` was more than 110 above `min_y` now generates up to its `max_y`.
- New veins now read vanilla's vein noises directly instead of through the Overworld's router (which
  stops at Y -60..51 and has none elsewhere). Checked equal to the bit over 200,000 points: existing
  veins generate exactly the same blocks.
- An option a vein file does not know (a misspelt name) is named by the reload report instead of being
  silently ignored.
- The `[extra_N]` slots of the config are kept for old configs, but newer options only go to vein files:
  their comment and the reload report say so.

## 1.3.0

- **Census totals for a group of ores.** `census ore <part of a name>` and the export page's search box
  now give the combined blocks, per-chunk figure and share of every ore that matches (all the stones
  one ore comes in, for example).
- **Groups on the census page.** An "All ores / Grouped" switch swaps the table between the full list
  and one row per group. Ores sharing a `c:ores/<name>` tag are grouped automatically (Coal = coal ore +
  every mod's coal variants), and "Group these ores" turns a search into a group of your own, kept in the
  browser. A group opens into its members and has its own profile by height and map.
- **The census is translated**: English, French, Spanish, German, Portuguese, Russian and Chinese, in
  the chat (the language of the game, sent by the client: still nothing to install on it) and on the
  page (the browser's language, or `?lang=`). The other commands stay in English for now.
- `gradlew test`: JUnit tests for the language files (same keys and placeholders in every language, and
  every key the page asks for) and for the grouping.

## 1.2.1

- **`/oreveintweaker strip` reworked.** It now runs a few chunks per tick, so the server no longer
  freezes: a progress bar (percentage, blocks removed, time left) is on the action bar and
  `strip cancel` stops it.
- **Choose what goes and what stays.** A new `[strip]` config section holds a `keep` list and a `remove`
  list (block ids from any mod, or `#tags`; `remove` wins, so even ores can go), the built-in rules as
  options (`keep_ores`, `keep_storage_blocks`, `keep_bedrock`), the height range (`min_y`, `max_y`) and
  the default radius. `strip keep|remove add|del|list|clear` edit the lists from the game, and the file
  stays editable by hand.
- **`strip only <blocks>`** removes just those blocks, once, ores included, and leaves the rest alone:
  `strip only 8 limestone`. The height can be given for one run: `strip [radius] [min_y max_y]`.
- **Pick blocks without typing ids**: `target` (the block you look at), `hand`, `hotbar`, `inventory`,
  an id (the mod name may be left out when only one block has that name) or a `#tag`, with suggestions.
- **Census page**: an ore's detail now opens inside the table, under its row, and `census export` ends
  with an `[open]` button that opens the page in the browser.
- Documentation: a vein file is now the documented way to add a vein; the three `[extra_N]` slots of the
  config are a footnote.

## 1.2.0

- **More veins**: one TOML file per vein in `config/oreveintweaker/veins/`, as many as you want (same
  options as `[extra_N]`; an `_example.toml` is written on first start). `/oreveintweaker reload`
  re-reads them without a restart and lists what is on, and any file it skipped with the reason. A vein
  keeps its shape whatever the other files are. Measured cost: about 1-2% of chunk generation time
  per vein.
- **Palettes**: `ore`, `raw_block` and `filler` accept `"block*weight, block"` lists, in the config file
  and in vein files. A single block generates exactly as before.
- **Higher limits**: `size` up to 4.5 (measured x4.49 the vein volume), `ore_amount` up to 5 (only ore,
  no filler), `raw_block_amount` up to 50 (nearly every ore is a raw block). Past those values the
  formulas are already at 100%.
- **New command `/oreveintweaker census [radius]`** (permission level 2): counts every ore, raw block and
  storage block in the loaded chunks around you. Built for packs with dozens of ores: the chat shows a
  short summary (the five most common ores as bars, the mods, buttons), `census list` pages through
  every ore, `census mod` gives the share of each mod, `census y` goes by slabs of 64 blocks of height
  and `census ore <name>` shows one ore's profile by height; clicking an ore's name opens it. The radius
  is in chunks (default 8, max 32). It counts what is in the world, so it covers other mods' ores too,
  and `[census] blocks` adds any other block to the count. With `export`, it writes to
  `config/oreveintweaker/census/` a self-contained **web page** (every ore, sortable and searchable,
  filtered by mod, with its height profile and a map of the chunks), two CSV files (the count of every
  block at every Y, exact, and of every block in every chunk) and an info file (seed, centre, radius,
  date). `census save <name>` keeps the counts and `census diff <name>` lists only what changed since,
  biggest change first. Bars keep to colours readable on the chat background.
- **Precision section re-measured** (README): the table now gives the vein volume the mod logs and the
  blocks actually placed, side by side, over the same 576 chunks. Nothing changed in generation: the
  figures are identical on the code from before the higher limits. Two of the old figures (`ore_amount = 2`
  and `raw_block_amount = 5`) could not be reproduced. Counts over one small area vary enormously
  (copper veins from 1 to 53,818 blocks over six areas), so the table compares settings on the same
  terrain; a new vein at `size = 1` has about four fifths of copper's volume and the same as iron's.
- **New command `/oreveintweaker strip [radius]`** (permission level 2): clears everything below Y 64
  around you except ores, raw and storage blocks and bedrock, to see the veins on their own. Radius 0
  to 16 chunks. No undo.

## 1.1.0

- New veins: `[extra_1]` to `[extra_3]` each add a new kind of large vein, off by default, with the
  same options as copper and iron plus `min_y` / `max_y` (at most 110 blocks tall). Shaped by
  vanilla's vein algorithm with their own ribbons; `size = 1` is about as much vein as vanilla copper.
- Server-side only: clients no longer need the mod, and the server list no longer flags a server that
  has it.

## 1.0.0

First release, for Forge 1.20.1, NeoForge 1.21.1 and NeoForge 26.1.

- Per vein type (`[copper]`, `[iron]`) in `config/oreveintweaker-common.toml`:
  - `enabled`: turn the large veins of that type off.
  - `size`: vein volume, calibrated so `2.0` is about twice vanilla's and `0.5` about half.
  - `ore_amount`: ore vs filler inside the veins.
  - `raw_block_amount`: share of raw ore blocks among the ore.
  - `ore`, `raw_block`, `filler`: rebuild the veins from any block, from any mod.
- Defaults are vanilla. Only chunks generated after a change are affected; the file reloads live.
