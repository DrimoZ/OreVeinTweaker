# Ore Vein Tweaker

Control Minecraft's large ore veins - the long ribbons of copper in granite and iron in tuff - from
plain config files: turn them off, resize them, make them richer or poorer, rebuild them from any block,
or add as many new kinds of veins as you want, one small file each: at any height, in any dimension or
biome, as ribbons, columns, layers or solid masses, even only where another vein is. Server-side only.

**[The guide is the wiki](https://github.com/DrimoZ/OreVeinTweaker/wiki)**: every option, recipes,
the census and strip commands, and how precise the numbers are.

[CurseForge](https://www.curseforge.com/minecraft/mc-mods/oreveintweaker) ·
[Report a bug](https://github.com/DrimoZ/OreVeinTweaker/issues)

## Quick start

1. Put the mod on your server, or in your mods folder for singleplayer. Players do not need it.
2. Start once, then edit `config/oreveintweaker-common.toml`, or add a vein file in
   `config/oreveintweaker/veins/` (copy `_example.toml`).
3. Explore **new** chunks: chunks already generated never change.

## Versions and building

| Branch | Minecraft | Loader | Java |
|---|---|---|---|
| `1.20.1` | 1.20.1 | Forge 47.2+ | 17 |
| `1.21.1` | 1.21.1 | NeoForge 21.1.252+ | 21 |
| `26.1` / `main` | 26.1.2 | NeoForge 26.1.2.112+ | 25 |

All versions have the same features; changes are made on the oldest branch and merged forward. Build:
`gradlew build`. The logo is generated: `java tools/GenerateLogo.java`. What differs between branches
is in [PORTING.md](PORTING.md).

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
