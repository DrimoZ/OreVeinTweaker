# Porting

One mixin, one target: `OreVeinifier.create(DensityFunction toggle, DensityFunction ridged,
DensityFunction gap, PositionalRandomFactory random)`. It wraps the toggle going in (`size`) and the
`NoiseChunk.BlockStateFiller` coming out (everything else); vanilla's vein algorithm is never copied.

A second one matters for the veins that look at the rock: `ChunkGeneratorMixin` counts the calls to
`StructureManager.shouldGenerateStructures()` in `ChunkGenerator.applyBiomeDecoration`, one per decoration step
in all three versions. Check that call with `javap -c` on any new version.

`VeinNoises.slope` rests on vanilla's noise formula (`NormalNoise.getValue`, `PerlinNoise.edgeValue`, the
12 gradients), the same in all three versions. If it changes, the bound must be worked out again: `OVT_HASH=1`
logs `LOST` when it is wrong.

That signature was identical in 1.20.1, 1.21.1 and 26.1 - check it first on any new version:

```
javap -p -cp <minecraft jar> net.minecraft.world.level.levelgen.OreVeinifier | grep create
```

What actually changed between branches is loader and vanilla API, never the logic:

| | 1.20.1 | 1.21.1 | 26.1 |
|---|---|---|---|
| Build | MDG `legacyforge` | MDG | MDG |
| Mappings at runtime | SRG - refmap required | Mojang | none (unobfuscated) |
| Mixin declared in | jar manifest `MixinConfigs` (set by hand in `build.gradle`) | `neoforge.mods.toml` | `neoforge.mods.toml` |
| Config | `ForgeConfigSpec` | `ModConfigSpec` | `ModConfigSpec` |
| Ids | `new ResourceLocation(s)` | `ResourceLocation.parse(s)` | `Identifier.parse(s)` |
| Mod constructor | `FMLJavaModLoadingContext.get()` | `(IEventBus, ModContainer)` | same |
| Chat buttons (`Chat.java`, the ore links of `CensusView`), census (`CensusScan.java`) | `new ClickEvent(Action.RUN_COMMAND, s)`, `new HoverEvent(Action.SHOW_TEXT, c)`, `level.getMinSection()` / `getMaxSection()`, `Tags` from Forge | same, `Tags` from NeoForge | `new ClickEvent.RunCommand(s)`, `new ClickEvent.CopyToClipboard(s)`, `new HoverEvent.ShowText(c)`, `getMinSectionY()` / `getMaxSectionY() + 1` (inclusive now), plus the `Identifier`, `hasPermission`, `getMinY()`, `ChunkPos.containing` and `x()`/`z()` changes below |
| Strip (`StripCommand.java`, `StripJob.java`, `StripList.java`, `BlockSet.java`) | `TickEvent.ServerTickEvent` (phase END), `ServerStoppingEvent` from Forge, `new ResourceLocation(s)`, `BuiltInRegistries.BLOCK.getTag(key)` / `getTagNames()`, `player.pick(d, 0, false)`, `sendSystemMessage(c, true)` for the action bar, `ConfigValue.set` + `save()`, `Tags` from Forge | `ServerTickEvent.Post`, `ServerStoppingEvent` from NeoForge, `ResourceLocation.parse(s)`, `Tags` from NeoForge | same plus the `Identifier`, `getMinSectionY()`, `ClickEvent` and `hasPermission` changes of Census, `BLOCK.get(tagKey)` for `getTag`, `listTagIds()` for `getTagNames()`, `inventory.getItem(i)` (the `items` field is private), `getMaxY()` (inclusive) for `getMaxBuildHeight() - 1`, `net.minecraft.util.Util` |
| Rocks (`Rocks.java`, `OreVeinTweaker.onTagsUpdated`) | `TagsUpdatedEvent` from Forge, `new ResourceLocation` / `tryParse`, `BuiltInRegistries.BLOCK.get(id)`, `getOptional` | `TagsUpdatedEvent` from NeoForge | same, plus `Identifier`; `BLOCK.getValue(id)` instead of `get(id)`; `TagsUpdatedEvent.ServerDataLoad` (`getUpdateCause()` is marked for removal) |
| Placing in rock (`VeinPlacer.placeInRock`) | `chunk.getSectionYFromSectionIndex(i)`, `Heightmap.Types.OCEAN_FLOOR_WG` | same | same |
| Surface estimate (`VeinPlacer.inNoiseStage`) | `preliminarySurfaceLevel` is `Integer.MAX_VALUE` in the Nether and the End | same | a density function of the router, a constant 0 there: `hasSurface` leaves it out |
| Fingerprints (`OVT_HASH`) | reference | the same | about one block in a million differs: vanilla's `nextDouble` uses a `float` constant there, which moves its noises by as much |
| Biome tags in the vein example (`oreveintweaker_examples/vein.toml`) | `#forge:is_desert` | `#c:is_desert` | same |
| Dev tools only (`DevTools`, `DevChecks`, `DevMeasures`) | `hasPermission(2)`, `getMinBuildHeight()`, `new ChunkPos(pos)`, `FMLLoader.isProduction()` | same | `Commands.hasPermission(LEVEL_GAMEMASTERS)`, `getMinY()`, `ChunkPos.containing(pos)` + `x()`, `FMLLoader.getCurrent().isProduction()`, `ClickEvent.SuggestCommand` |
| Census language (`Chat.translate`), ore tags (`CensusScan.nameOf`) | `player.getLanguage()` (a Forge patch), `state.getTags()` | `player.clientInformation().language()`, `state.getTags()` | `player.clientInformation().language()`, `state.tags()`, `TagKey.location()` |
| Vein files, palettes | `net.minecraftforge.fml.loading.FMLPaths`, `ResourceLocation.tryParse`, `RegisterCommandsEvent` in `net.minecraftforge.event` | `net.neoforged.fml.loading.FMLPaths`, `net.neoforged.neoforge.event.RegisterCommandsEvent` | same, `Identifier.tryParse` |
| New vein hook (`NoiseChunkMixin`, `ChunkContext`, `VeinPlacer`), dimension test (`DevChecks.countInEveryDimension`) | `ResourceLocation`, `dimension().location()`, `BLOCK.get(id)`, `getMinBuildHeight()`/`getMaxBuildHeight()` | same | `Identifier`, `dimension().identifier()`, `BLOCK.getValue(id)`, `getMinY()`/`getMaxY()` (inclusive). The mixin targets (`NoiseChunk.forChunk`, `blockStateRule`, `ChunkAccess.levelHeightAccessor`) are the same on all three |
| Biome and dimension filters (`VeinBounds`, `VeinRules.checkWorld`, `VeinFileParser`) | `registryOrThrow(Registries.BIOME)`, `registry.getTag(tag)`, `ResourceKey.location()` | same | `lookupOrThrow(Registries.BIOME)`, `registry.get(tag)`, `ResourceKey.identifier()` (`TagKey.location()` keeps its name) |
| `/benchgen` (dev) | `net.minecraft.world.level.chunk.ChunkStatus` | `...chunk.status.ChunkStatus` | same as 1.21.1 |
| Keys (`KeyBinds.java`, client only) | `RegisterKeyMappingsEvent` from Forge, `TickEvent.ClientTickEvent` (phase END), `new KeyMapping(name, key, "key.categories.oreveintweaker")`, `displayClientMessage(c, true)`, `FMLEnvironment.dist` | same from NeoForge, `ClientTickEvent.Post` | `KeyMapping.Category` (an `Identifier`, named by `key.category.oreveintweaker.keys` in the lang files) registered with `registerCategory`, `sendOverlayMessage(c)`, `FMLEnvironment.getDist()` |

## 26.3

The `ore_veins_enabled` noise setting is replaced by a `minecraft:ore_vein` material rule in the 26.3
snapshots. Expect `OreVeinifier` to move; re-check the target before porting, and the measured
`vein_toggle` table in `VeinMath` (logged at every dev start by `DevMeasures.logToggleShares`: compare it if the vein noise changed).
