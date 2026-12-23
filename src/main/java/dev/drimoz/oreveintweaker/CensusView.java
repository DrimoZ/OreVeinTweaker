package dev.drimoz.oreveintweaker;

import dev.drimoz.oreveintweaker.CensusScan.BlockCount;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.io.IOException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A census in the chat. A modpack has 30 to 100 ores and the chat shows 10 lines, so the summary is short and
 * buttons lead to the rest. Each method returns the result of its command.
 */
final class CensusView {
    private static final int SUMMARY_ORES = 5;
    private static final int ORES_PER_PAGE = 8;
    private static final int MAX_MODS = 8;
    private static final int MAX_CHANGES = 7;
    private static final int MAX_MATCHES = 6;
    private static final int SECTIONS_PER_SLAB = 4;
    private static final int BAR_LENGTH = 8;
    private static final String GRAPH_LEVELS = "▁▂▃▄▅▆▇█";
    /** A chat line holds about 256 KB. */
    private static final int MAX_COPIED_TEXT = 200_000;

    /**
     * Only bars are coloured, never text. These colours keep a contrast of 3:1 on the lightest chat background;
     * DARK_GRAY, BLUE, DARK_BLUE, DARK_RED and DARK_PURPLE are under 2:1.
     */
    private static final ChatFormatting[] BAR_COLORS = {ChatFormatting.LIGHT_PURPLE, ChatFormatting.DARK_GREEN,
            ChatFormatting.DARK_AQUA, ChatFormatting.GOLD, ChatFormatting.GREEN, ChatFormatting.AQUA, ChatFormatting.RED,
            ChatFormatting.YELLOW};

    private final CommandSourceStack source;
    private final CensusScan scan;

    CensusView(CommandSourceStack source, CensusScan scan) {
        this.source = source;
        this.scan = scan;
    }

    private String translate(String key, Object... args) {
        return Chat.translate(source, key, args);
    }

    private void send(String text) {
        Chat.send(source, text);
    }

    private void send(Component line) {
        Chat.send(source, line);
    }

    /** The first line of every view. False when there is no ore to show, which it then says. */
    boolean header() {
        int area = scan.side() * scan.side();
        int loaded = scan.loadedChunks();
        String dimension = scan.level.dimension().location().getPath();
        if (!scan.unknownIds.isEmpty()) send(translate("unknown_ids", String.join(", ", scan.unknownIds)));
        if (loaded == 0) {
            send(translate("no_chunks", dimension, scan.radius * 16));
            return false;
        }
        if (scan.rankedOres.isEmpty()) {
            send(translate("no_ore", dimension, loaded, area));
            return false;
        }
        MutableComponent line = Component.literal(translate("header", dimension, loaded, area, scan.rankedOres.size(),
                Chat.number(scan.oreTotal), perChunk(scan.oreTotal)));
        if (loaded < area) line.append(Chat.gray("  " + translate("only_loaded")));
        send(line);
        return true;
    }

    // ---- Summary, list, mods ----

    int summary() {
        sendSummary(true);
        return scan.totals.size();
    }

    private void sendSummary(boolean withExportButton) {
        scan.rankedOres.stream().limit(SUMMARY_ORES).forEach(this::sendBlock);
        List<String> mods = oresByMod().stream().map(mod -> mod.name() + " " + percent(mod.blocks(), scan.oreTotal)).toList();
        if (mods.size() > 1) {
            String more = mods.size() > 3 ? ", +" + (mods.size() - 3) : "";
            send("  " + translate("mods", String.join(", ", mods.stream().limit(3).toList()) + more));
        }
        MutableComponent buttons = Component.literal("  ")
                .append(Chat.commandButton(translate("btn_all", scan.rankedOres.size()),
                        CensusCommand.COMMAND + "list 1 " + scan.radius, translate("tip_all", ORES_PER_PAGE))).append(" ")
                .append(button("btn_mods", "mod " + scan.radius, "tip_mods")).append(" ")
                .append(button("btn_heights", "y " + scan.radius, "tip_heights"));
        if (withExportButton) buttons.append(" ").append(button("btn_export", scan.radius + " export", "tip_export"));
        send(buttons);
    }

    private Component button(String labelKey, String command, String tooltipKey) {
        return Chat.commandButton(translate(labelKey), CensusCommand.COMMAND + command, translate(tooltipKey));
    }

    int list(int wantedPage) {
        List<BlockCount> blocks = scan.ranked();
        int pages = (blocks.size() + ORES_PER_PAGE - 1) / ORES_PER_PAGE;
        int page = Math.min(wantedPage, pages);
        blocks.stream().skip((long) (page - 1) * ORES_PER_PAGE).limit(ORES_PER_PAGE).forEach(this::sendBlock);

        MutableComponent navigation = Component.literal("  ");
        if (page > 1) navigation.append(pageButton("< " + (page - 1), page - 1, "tip_prev")).append(" ");
        navigation.append(Chat.gray(translate("page_of", page, pages)));
        if (page < pages) navigation.append(" ").append(pageButton((page + 1) + " >", page + 1, "tip_next"));
        send(navigation);
        return blocks.size();
    }

    private Component pageButton(String label, int page, String tooltipKey) {
        return Chat.commandButton(label, CensusCommand.COMMAND + "list " + page + " " + scan.radius, translate(tooltipKey));
    }

    /** An ore with the bar of its share, or another block without. The name leads to its page. */
    private void sendBlock(BlockCount block) {
        String name = block.name();
        MutableComponent line = Component.literal("  ");
        if (scan.ores.contains(name)) {
            appendBar(line, block.count(), scan.rankedOres.get(0).count(), barColor(name));
        } else {
            line.append(Chat.gray("  " + translate("block") + "  "));
        }
        line.append(Component.literal(name).withStyle(oreLink(name, ChatFormatting.WHITE)
                .withHoverEvent(Chat.tooltip(translate("tip_ore")))));
        line.append(Chat.gray("  " + Chat.number(block.count())));
        send(line);
    }

    private Style oreLink(String name, ChatFormatting color) {
        return Style.EMPTY.withColor(color).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                CensusCommand.COMMAND + "ore " + scan.radius + " " + name));
    }

    /**
     * A bar and the share of all ores. The bar is full for the highest count of the list, not for 100%: in a list of
     * 40 ores, every bar would be one cell long.
     */
    private void appendBar(MutableComponent line, long count, long highestCount, ChatFormatting color) {
        int full = (int) Math.max(1, Math.round((double) count / highestCount * BAR_LENGTH));
        line.append(Component.literal("█".repeat(full)).withStyle(color));
        line.append(Component.literal("░".repeat(BAR_LENGTH - full)).withStyle(ChatFormatting.DARK_GRAY));
        line.append(Chat.gray(String.format(Locale.ROOT, " %4.1f%% ", 100.0 * count / scan.oreTotal)));
    }

    private static ChatFormatting barColor(String name) {
        String path = name.substring(name.indexOf(':') + 1);
        if (path.contains("coal")) return ChatFormatting.GRAY;
        if (path.contains("iron") || path.contains("quartz")) return ChatFormatting.WHITE;
        if (path.contains("copper")) return ChatFormatting.GOLD;
        if (path.contains("gold")) return ChatFormatting.YELLOW;
        if (path.contains("redstone")) return ChatFormatting.RED;
        if (path.contains("lapis")) return ChatFormatting.DARK_AQUA;
        if (path.contains("diamond")) return ChatFormatting.AQUA;
        if (path.contains("emerald")) return ChatFormatting.GREEN;
        return BAR_COLORS[Math.floorMod(name.hashCode(), BAR_COLORS.length)];
    }

    private record ModOres(String name, long blocks, int ores) {
        private ModOres plus(ModOres other) {
            return new ModOres(name, blocks + other.blocks, ores + other.ores);
        }
    }

    private List<ModOres> oresByMod() {
        Map<String, ModOres> mods = new HashMap<>();
        for (BlockCount ore : scan.rankedOres) {
            String mod = CensusScan.modOf(ore.name());
            mods.merge(mod, new ModOres(mod, ore.count(), 1), ModOres::plus);
        }
        return mods.values().stream().sorted(Comparator.comparingLong(ModOres::blocks).reversed()).toList();
    }

    int mods() {
        List<ModOres> mods = oresByMod();
        for (ModOres mod : mods.subList(0, Math.min(MAX_MODS, mods.size()))) {
            MutableComponent line = Component.literal("  ");
            appendBar(line, mod.blocks(), mods.get(0).blocks(), ChatFormatting.AQUA);
            line.append(Component.literal(mod.name()).withStyle(ChatFormatting.WHITE));
            line.append(Chat.gray("  " + translate(mod.ores() == 1 ? "ore_one" : "ore_many", mod.ores())));
            send(line);
        }
        if (mods.size() > MAX_MODS) send("  " + translate("more_mods", mods.size() - MAX_MODS));
        return mods.size();
    }

    // ---- Heights, one ore ----

    /** Slabs of 64 blocks from the top, as six lines fit in the chat. */
    int heights() {
        int minSection = scan.level.getMinSection();
        int lines = 0;
        for (int top = scan.level.getMaxSection(); top > minSection; top -= SECTIONS_PER_SLAB) {
            int bottom = Math.max(minSection, top - SECTIONS_PER_SLAB);
            Map<String, Long> slab = new HashMap<>();
            for (int sectionY = bottom; sectionY < top; sectionY++) {
                scan.countsInSection(sectionY).forEach((name, count) -> {
                    if (scan.ores.contains(name)) slab.merge(name, count, Long::sum);
                });
            }
            if (slab.isEmpty()) continue;
            long total = slab.values().stream().mapToLong(Long::longValue).sum();
            List<String> mostCommon = slab.entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(3)
                    .map(ore -> shortName(ore.getKey()) + " " + percent(ore.getValue(), total)).toList();
            send("  Y " + bottom * 16 + " to " + (top * 16 - 1) + ": " + Chat.number(total) + "  " + String.join(", ", mostCommon));
            lines++;
        }
        return lines;
    }

    int ore(String query) {
        List<String> found = OreMatch.match(scan.totals.keySet(), query);
        if (found.isEmpty()) {
            send(translate("none_found", query, scan.totals.size()));
            return 0;
        }
        if (found.size() == 1) sendProfile(found.get(0));
        else sendMatches(found);
        return found.size();
    }

    /** Several ores match: often one ore in several rocks, so their total comes first. */
    private void sendMatches(List<String> names) {
        OreMatch.Group group = OreMatch.group(names, scan.ores, scan.totals);
        if (group.ores() > 1) {
            send("  " + translate("group_total", group.ores(), Chat.number(group.blocks()), perChunk(group.blocks()),
                    percent(group.blocks(), scan.oreTotal)));
        }
        MutableComponent line = Component.literal("  " + translate("which") + " ");
        names.stream().limit(MAX_MATCHES).forEach(name ->
                line.append(Component.literal(name + " ").withStyle(oreLink(name, ChatFormatting.AQUA))));
        if (names.size() > MAX_MATCHES) line.append(Chat.gray(translate("more_names", names.size() - MAX_MATCHES)));
        send(line);
    }

    private void sendProfile(String name) {
        long total = scan.totals.get(name);
        String text = scan.ores.contains(name)
                ? translate("ore_info_ore", name, Chat.number(total), perChunk(total), percent(total, scan.oreTotal))
                : translate("ore_info", name, Chat.number(total), perChunk(total));
        send("  " + text);

        int minSection = scan.level.getMinSection(), maxSection = scan.level.getMaxSection();
        long[] counts = new long[maxSection - minSection];
        long highest = 0;
        for (int i = 0; i < counts.length; i++) {
            counts[i] = scan.countsInSection(minSection + i).getOrDefault(name, 0L);
            highest = Math.max(highest, counts[i]);
        }
        StringBuilder graph = new StringBuilder();
        for (long count : counts) {
            graph.append(count == 0 ? '·' : GRAPH_LEVELS.charAt((int) Math.round(7.0 * count / highest)));
        }
        send("  " + translate("profile", minSection * 16, graph, maxSection * 16 - 1));
        int low = minSection + sectionHolding(counts, total * 0.25);
        int high = minSection + sectionHolding(counts, total * 0.75);
        send("  " + translate("half", low * 16, high * 16 + 15));
    }

    /** The section where the count from the bottom reaches {@code target}. */
    private static int sectionHolding(long[] counts, double target) {
        long sum = 0;
        for (int i = 0; i < counts.length; i++) {
            sum += counts[i];
            if (sum >= target) return i;
        }
        return counts.length - 1;
    }

    // ---- Save, diff, export ----

    int save(String name) {
        try {
            CensusSave.of(scan).write(name);
        } catch (IOException e) {
            send(translate("save_failed", e.getMessage()));
            return 0;
        }
        send(translate("saved", name));
        return scan.totals.size();
    }

    private record Change(String name, double before, double after) {
        /** Under 0.05 a chunk, a count is noise. */
        private boolean isWorthComparing() {
            return before >= 0.05 || after >= 0.05;
        }

        private boolean isReal() {
            return Math.abs(after - before) > 0.005 * Math.max(before, after);
        }

        private double amount() {
            return Math.abs(after - before);
        }
    }

    /** Compares per chunk, as the two areas may not have the same size. Shows what changed, the biggest change first. */
    int diff(String name) {
        CensusSave saved;
        try {
            saved = CensusSave.read(name);
        } catch (IOException e) {
            OreVeinTweaker.LOG.debug("Cannot read a saved census", e);
            send(translate("no_saved", name));
            return 0;
        }
        if (saved.dimension() != null && !saved.dimension().equals(scan.dimension())) {
            send(translate("wrong_dim", name, saved.dimension(), scan.dimension()));
            return 0;
        }

        CensusSave current = CensusSave.of(scan);
        Set<String> names = new HashSet<>(saved.totals().keySet());
        names.addAll(scan.totals.keySet());
        List<Change> compared = names.stream()
                .map(block -> new Change(block, saved.perChunk(block), current.perChunk(block)))
                .filter(Change::isWorthComparing).toList();
        List<Change> changes = compared.stream().filter(Change::isReal)
                .sorted(Comparator.comparingDouble(Change::amount).reversed()).toList();
        send(translate("compared", name, saved.chunks()));
        if (changes.isEmpty()) {
            send("  " + translate("unchanged_all", compared.size()));
            return 0;
        }
        changes.stream().limit(MAX_CHANGES).forEach(this::sendChange);
        if (changes.size() > MAX_CHANGES) send("  " + translate("more_changed", changes.size() - MAX_CHANGES));
        if (compared.size() > changes.size()) send("  " + translate("unchanged", compared.size() - changes.size()));
        return changes.size();
    }

    private void sendChange(Change change) {
        double before = change.before(), after = change.after();
        String ratio = before == 0 ? translate("is_new") : String.format(Locale.ROOT, "%+.0f%%", 100 * (after - before) / before);
        send(Component.literal(String.format(Locale.ROOT, "  %s  %.1f -> %.1f  %s", change.name(), before, after, ratio))
                .withStyle(after > before ? ChatFormatting.GREEN : ChatFormatting.RED));
    }

    int export() {
        sendSummary(false);
        CensusExport files;
        try {
            files = CensusExport.write(scan);
        } catch (IOException e) {
            send(translate("export_failed", e.getMessage()));
            return scan.totals.size();
        }
        MutableComponent line = Component.literal("  " + translate("exported", scan.millis) + " ")
                .append(button("btn_open", "open " + files.page().getFileName(), "tip_open")).append(" ")
                .append(Chat.copyButton(translate("btn_path"), files.page().toAbsolutePath().toString(), translate("tip_copy")));
        if (files.heightTable().length() <= MAX_COPIED_TEXT) {
            line.append(" ").append(Chat.copyButton(translate("btn_table"), files.heightTable(), translate("tip_copy")));
        }
        send(line);
        send("  " + files.page().getParent().toAbsolutePath());
        return scan.totals.size();
    }

    // ---- Texts ----

    /** "coal" for coal_ore. */
    private static String shortName(String name) {
        String path = name.substring(name.indexOf(':') + 1);
        return path.endsWith("_ore") ? path.substring(0, path.length() - "_ore".length()) : path;
    }

    private String perChunk(long count) {
        double value = count / (double) scan.loadedChunks();
        return String.format(Locale.ROOT, value < 10 ? "%.1f" : "%,.0f", value);
    }

    private static String percent(long part, long whole) {
        double value = 100.0 * part / whole;
        return String.format(Locale.ROOT, value < 10 ? "%.1f%%" : "%.0f%%", value);
    }
}
