# Store copy

Paste-ready text for the CurseForge (and Modrinth) project page. Short on purpose: it sells the mod
and gets a player started. Every option, number and recipe lives in the GitHub wiki only
(https://github.com/DrimoZ/OreVeinTweaker/wiki), which the page links to: change them there, never here.

The banner and section headers are `docs/store-art/`, from `java tools/Banners.java`, linked from GitHub.


## Summary

> One line, 256 characters at most, shown under the name in every search result.

Control the large ore veins: turn iron or copper veins off, resize them, make them richer or poorer,
rebuild them from any block - or add as many new kinds of veins as you want. Plain config files, server-side only.

## Categories

Main: **World Gen**. Additional: Ores and Resources, Utility & QoL, Server Utility.

## Licence field

Custom. Point it at `LICENSE` in the repository: MIT for the code, all rights reserved for the
artwork with redistribution granted.

## Description

<!-- Everything below this line is pasted into CurseForge's Markdown editor as-is. -->

![Ore Vein Tweaker](https://raw.githubusercontent.com/DrimoZ/OreVeinTweaker/main/docs/store-art/banner.png)

Deep underground, Minecraft hides **large ore veins**: long ribbons of copper in granite and of iron in
tuff, studded with raw ore blocks. **Ore Vein Tweaker** lets you decide what they look like.

![What it does](https://raw.githubusercontent.com/DrimoZ/OreVeinTweaker/main/docs/store-art/header_features.png)

- 🚫 **Turn them off** - iron, copper, or both
- 📏 **Size and number** - bigger or smaller veins, and more or fewer of them, set apart
- 💎 **Richer or poorer** - more ore and raw blocks, or fewer
- 🧱 **Rebuild them** from any block of any mod - zinc veins for Create, gold veins...
- ✨ **Add new veins** - as many as you want, one small file each, at the heights you choose
- 🗺️ **Anywhere you want** - the Nether, the End, modded dimensions; only in some biomes, or never in some
- 🏛️ **Other shapes** - upright columns, flat layers, solid masses, or a shape of your own: tubes, walls, giant pillars
- 🪨 **The right ore in each rock** - marble tin ore in marble, slate tin ore in slate, found by itself, with the ore blocks of any mod
- ⚖️ **Plain percentages** - `ore_percent = 40`, spread out or all in the heart of the vein
- 🔗 **Veins that follow veins** - anthracite only where there is coal
- 🎲 **Mix blocks** - `"create:zinc_ore*3, minecraft:copper_ore"`: weighted palettes for ore, raw blocks and filler
- 📊 **Count your ores** - `/oreveintweaker census` shows how much of each ore is around you, even with dozens of modded ores: a short summary in the chat, a web page with everything (sortable, by mod, by height, grouped by ore: a mod's dense or per-stone variants add up to one row) and CSV files, and a comparison of two configs. In English, French, Spanish, German, Portuguese, Russian and Chinese

A config file, and one small file per new vein. No datapack. **Server-side only**: players don't need it.
Works with terrain mods like Terralith and Tectonic.

![Quick start](https://raw.githubusercontent.com/DrimoZ/OreVeinTweaker/main/docs/store-art/header_start.png)

1. Put the mod on your **server** - or in your mods folder for singleplayer.
2. Launch once, then open `config/oreveintweaker-common.toml`.
3. Change a value, save, and explore **new chunks**. No restart needed.

> ⚠️ Chunks that are already generated never change. Best on a new world, or as a modpack default.

![Options](https://raw.githubusercontent.com/DrimoZ/OreVeinTweaker/main/docs/store-art/header_options.png)

`config/oreveintweaker-common.toml` tunes the two vanilla veins. **Every new vein is its own small
file** in `config/oreveintweaker/veins/` - the first launch writes an example to copy, and
`/oreveintweaker reload` applies them. Every option is explained inside the files, and in the wiki:

- [Config file](https://github.com/DrimoZ/OreVeinTweaker/wiki/Config-file) - copper and iron: off, size, richness, blocks
- [Vein files](https://github.com/DrimoZ/OreVeinTweaker/wiki/Vein-files) - every option of a new vein
- [Shapes](https://github.com/DrimoZ/OreVeinTweaker/wiki/Shapes) - ribbons, columns, layers, masses, and your own
- [Ore by rock](https://github.com/DrimoZ/OreVeinTweaker/wiki/Ore-by-rock) - the ore block of each rock, and veins in chosen rocks only
- [Where veins generate](https://github.com/DrimoZ/OreVeinTweaker/wiki/Where-veins-generate) - dimensions, biomes, and veins only near another one

![Recipes](https://raw.githubusercontent.com/DrimoZ/OreVeinTweaker/main/docs/store-art/header_recipes.png)

**Gold veins at iron's heights**: one file, five lines.
```toml
# config/oreveintweaker/veins/gold.toml
ore = "minecraft:deepslate_gold_ore"
raw_block = "minecraft:raw_gold_block"
filler = "minecraft:smooth_basalt"
min_y = -60
max_y = -10
```

More, from one line to a whole modpack: **[Recipes](https://github.com/DrimoZ/OreVeinTweaker/wiki/Recipes)**.

![FAQ](https://raw.githubusercontent.com/DrimoZ/OreVeinTweaker/main/docs/store-art/header_faq.png)

- **My existing world?** Only newly generated chunks change.
- **Do players need the mod?** Not on a server. In singleplayer, yes. On their client it only adds two
  optional strip keys, unbound until set.
- **Normal iron and copper ore?** Untouched - only the large veins.
- **Other dimensions?** Vanilla's copper and iron veins are Overworld only; new veins go in any
  dimension you list, the Nether, the End and modded ones included.
- **More veins, not bigger ones?** `frequency = 3` in a vein file: three times as many, each the same size.
- **Other shapes than ribbons?** `shape = "column"`, `"layer"` or `"mass"` in a vein file, or your own shape file.
- **One ore block per rock?** `match_rock = true` in a vein file: [Ore by rock](https://github.com/DrimoZ/OreVeinTweaker/wiki/Ore-by-rock).
- **A vein only where another one is?** `near = "coal"` in a vein file: anthracite only in the coal zones.
- **Only in some biomes?** `biomes` and `except_biomes`, by id or tag, for every vein, copper and iron
  included.
- **Dynamic Ore Veins?** It replaces the same generator: use one or the other.
- **Modpacks?** Yes, no need to ask. Credit appreciated, never required.

![Versions](https://raw.githubusercontent.com/DrimoZ/OreVeinTweaker/main/docs/store-art/header_versions.png)

| Minecraft | Loader | Java |
|---|---|---|
| 1.20.1 | Forge 47.2+ | 17 |
| 1.21.1 | NeoForge 21.1.252+ | 21 |
| 26.1.2 | NeoForge 26.1.2.112+ | 25 |

[Full guide](https://github.com/DrimoZ/OreVeinTweaker/wiki) ·
[Source](https://github.com/DrimoZ/OreVeinTweaker) ·
[Report a bug](https://github.com/DrimoZ/OreVeinTweaker/issues)

<!-- End of the pasted description. -->


## Release checklist: 1.6.0

1.5.0 is on CurseForge, Modrinth and GitHub, so the 1.6.0 files carry the `## 1.6.0` section only. Use the
one of the `26.1` branch: it has one more line, for 26.1.

- [x] Version `1.6.0` in `gradle.properties` on the three branches, `## 1.6.0` heading in `CHANGELOG.md`.
- [x] Three jars from `gradlew build`, uploaded 2026-12-23 to CurseForge (under review, published
      automatically once approved) and the GitHub release `v1.6.0`.
- [ ] Not uploaded to Modrinth: the project is unlisted there (seen 2026-12-23), see its moderation page.
- [x] The description above pasted again on CurseForge (own shapes, ore by rock, percentages).
- [x] The wiki pushed at the same time. Its pages mark what is new with **(1.6.0)**.
- [x] Environment unchanged: **Server** required, **client optional**.

## Release checklist: 1.5.0

1.4.0 went to CurseForge only (2026-12-16): no Modrinth version, no GitHub release. So the 1.5.0 files
carry the `## 1.5.0` section on CurseForge, and both `## 1.5.0` and `## 1.4.0` on Modrinth and GitHub.

- [x] Version `1.5.0` in `gradle.properties` on the three branches, `## 1.5.0` heading in `CHANGELOG.md`.
- [x] Three jars from `gradlew build`, uploaded 2026-12-21 to CurseForge (under review, published
      automatically once approved), Modrinth (`1.5.0+<minecraft>`) and the GitHub release `v1.5.0`.
- [x] The description above pasted again on CurseForge and Modrinth (the Modrinth save went through
      while the project is still under review; it now carries the census line too).
- [x] The wiki pushed at the same time. Its pages mark what is new with **(1.4.0)** and **(1.5.0)**.
- [ ] Environment unchanged: **Server** required, **client optional** - the client only adds the two
      strip keys.

## Release checklist: 1.3.0

1.2.0 is the last version published on CurseForge; 1.2.1 was never uploaded, so 1.3.0 carries its
changes too (the changelog of the files lists both). It is an update of the same project: the summary
and the description above do not change, except the census line (groups and languages).

- [x] The GitHub repository `DrimoZ/OreVeinTweaker` exists and has all branches - the page links to
      its README as the full guide.
- [ ] Gallery (optional): before/after screenshots of the same seed, taken with `/oreveintweaker strip`
      (clears the stone around you so the veins show; use a throwaway world), and the census page
      (`census export`, then open the `.html` it wrote; the **Grouped** view with a modded pack is
      the one worth showing).
- [x] Three files, release type **Release**, each with the `## 1.3.0` section of `CHANGELOG.md`
      (the jars are `oreveintweaker-1.3.0+<minecraft>.jar`, from `gradlew build` on each branch).
      Uploaded 2026-11-25 to CurseForge (waiting for approval) and to Modrinth (three versions
      `1.3.0+<minecraft>`); also attached to the GitHub release `v1.3.0`. The files:

| File | Game version | Loader | Java |
|---|---|---|---|
| the jar built on branch `1.20.1` | 1.20.1 | Forge | 17 |
| the jar built on branch `1.21.1` | 1.21.1 | NeoForge | 21 |
| the jar built on branch `26.1` | 26.1.2 | NeoForge | 25 |

- [x] Modrinth: gallery image (the banner), tags (Utility, World Generation) and content disclosures
      are set, and the project was **submitted for review** on 2026-11-25.
      It is public once the moderators approve it. The census line above is in the CurseForge
      description; on Modrinth it still has to be pasted (Settings > Description): while the project is
      in review, Modrinth refuses any save because its link check fails on every GitHub link (tracker,
      source, wiki, banner images), although they answer 200. Retry once the review is done.

- [ ] Environment: **Server** required, **client optional** (`displayTest = "IGNORE_ALL_VERSION"`, no
      packets). Check once per loader that an unmodded client joins a server that has it.
