package dev.drimoz.oreveintweaker;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Names and tags as real mods write them (AllTheOres, FTB Materials, Tinkers, Immersive Geology), and KubeJS-like ones. */
class RockMatchTest {
    private static final List<String> ROCKS = List.of("minecraft:stone", "minecraft:deepslate", "minecraft:netherrack",
            "minecraft:end_stone", "minecraft:andesite", "mineralogy:marble", "mineralogy:rock_salt", "quark:marble");

    /** @param ores ore ids to their tags, separated by spaces */
    private static Map<String, String> match(String ore, Map<String, String> ores) {
        Map<String, List<String>> tags = new HashMap<>();
        ores.forEach((id, t) -> tags.put(id, t.isEmpty() ? List.of() : List.of(t.split(" "))));
        Collection<String> blocks = new ArrayList<>(ROCKS);
        blocks.addAll(tags.keySet());
        Map<String, String> out = new TreeMap<>();
        new RockMatch(blocks, id -> tags.getOrDefault(id, List.of()), ROCKS).variants(ore).forEach((r, v) -> out.put(r, v.ore()));
        return out;
    }

    @Test
    void untaggedNames() {
        assertEquals(Map.of("marble", "kubejs:marble_coal_ore", "andesite", "kubejs:coal_ore_andesite",
                        "rock_salt", "kubejs:coal_ore_in_rock_salt", "mineralogy_marble", "kubejs:mineralogy_marble_coal_ore"),
                match("kubejs:coal_ore", Map.of("kubejs:coal_ore", "", "kubejs:marble_coal_ore", "", "kubejs:coal_ore_andesite", "",
                        "kubejs:coal_ore_in_rock_salt", "", "kubejs:mineralogy_marble_coal_ore", "", "kubejs:marble_charcoal_ore", "")));
    }

    @Test
    void everyModsRockOfThatName() {
        var v = new RockMatch(List.of("mineralogy:marble", "quark:marble", "a:tin_ore", "a:marble_tin_ore"), id -> List.of(), List.of())
                .variants("a:tin_ore").get("marble");
        assertEquals(Set.of("mineralogy:marble", "quark:marble"), v.rocks());
    }

    @Test
    void rockInTheMiddleAndShortNames() {
        assertEquals(Map.of("end_stone", "ftb:tin_end_ore", "netherrack", "ftb:tin_nether_ore", "stone", "ftb:tin_stone_ore"),
                match("ftb:tin_deepslate_ore", Map.of("ftb:tin_deepslate_ore", "", "ftb:tin_end_ore", "", "ftb:tin_nether_ore", "",
                        "ftb:tin_stone_ore", "")));
    }

    @Test
    void tagWhenTheNameSaysNothing() {
        assertEquals(Map.of("netherrack", "tconstruct:cobalt_ore"), match("kubejs:cobalt_ore", Map.of(
                "kubejs:cobalt_ore", "forge:ores/cobalt", "tconstruct:cobalt_ore", "forge:ores/cobalt forge:ores_in_ground/netherrack")));
    }

    @Test
    void otherOresAndDenseOnesAreLeftAlone() {
        assertEquals(Map.of("deepslate", "minecraft:deepslate_coal_ore"), match("minecraft:coal_ore", Map.of(
                "minecraft:coal_ore", "forge:ores/coal forge:ores_in_ground/stone",
                "minecraft:deepslate_coal_ore", "forge:ores/coal forge:ores_in_ground/deepslate",
                "dense:dense_coal_ore", "forge:ores/coal forge:ores_in_ground/stone",
                "dense:dense_deepslate_coal_ore", "forge:ores/coal forge:ores_in_ground/deepslate",
                "gems:marble_coal_ore", "forge:ores/fake_coal")));
    }

    @Test
    void sameModFirstThenATieIsSaid() {
        var m = new RockMatch(List.of("x:marble", "a:tin_ore", "z:marble_tin_ore", "b:marble_tin_ore", "x:chalk",
                "a:chalk_tin_ore", "b:chalk_tin_ore"), id -> List.of(), List.of()).variants("a:tin_ore");
        assertEquals("b:marble_tin_ore", m.get("marble").ore());
        assertTrue(m.get("marble").ambiguous());
        assertEquals("a:chalk_tin_ore", m.get("chalk").ore());
        assertFalse(m.get("chalk").ambiguous());
    }

    @Test
    void anOreNamedAfterARockKeepsItsName() {
        assertEquals(Map.of("marble", "a:marble_rock_salt_ore"),
                match("a:rock_salt_ore", Map.of("a:rock_salt_ore", "", "a:marble_rock_salt_ore", "", "a:marble_ore", "")));
    }

    @Test
    void immersiveGeology() {
        assertEquals(Map.of("andesite", "immersivegeology:minecraft_normal_ore_block_anthracite_andesite"),
                match("immersivegeology:minecraft_normal_ore_block_anthracite_stone", Map.of(
                        "immersivegeology:minecraft_normal_ore_block_anthracite_stone", "",
                        "immersivegeology:minecraft_rich_ore_block_anthracite_andesite", "",
                        "immersivegeology:minecraft_normal_ore_block_anthracite_andesite", "")));
    }
}
