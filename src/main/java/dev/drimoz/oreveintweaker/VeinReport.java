package dev.drimoz.oreveintweaker;

import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/** What a rebuild of the rules found, line by line: `/oreveintweaker reload` shows it, and the log keeps it. */
final class VeinReport {
    private record Line(String text, boolean isWarning) {}

    private final List<Line> lines = new ArrayList<>();

    void info(String text) {
        lines.add(new Line("  " + text, false));
    }

    /** Something to look at in the vein described just above. */
    void warnAboutVein(String text) {
        lines.add(new Line("    " + text, true));
    }

    void warn(String text) {
        lines.add(new Line("  " + text, true));
    }

    void title(String text) {
        lines.add(0, new Line(text, false));
    }

    void addAll(VeinReport other) {
        lines.addAll(other.lines);
    }

    List<String> texts() {
        return lines.stream().map(Line::text).toList();
    }

    void log() {
        for (Line line : lines) {
            if (line.isWarning()) OreVeinTweaker.LOG.warn(line.text());
            else OreVeinTweaker.LOG.info(line.text());
        }
    }

    boolean saysTheSameAs(VeinReport other) {
        return lines.equals(other.lines);
    }

    /**
     * One line for the vein, then the blocks its options name that this game does not have.
     *
     * @param details what is known besides the settings (heights, counts), null = nothing
     */
    void vein(String name, Vein vein, double size, @Nullable String details) {
        if (!vein.enabled()) {
            info(name + ": off");
            return;
        }
        info(name + ": " + (details == null ? "" : details + ", ") + "size " + number(size) + ", " + content(vein)
                + vein.bounds().describe());

        Set<String> unknown = new LinkedHashSet<>();
        Set<String> fallbacks = new LinkedHashSet<>();
        Stream.of(vein.ore(), vein.deepslateOre(), vein.raw(), vein.filler()).filter(Objects::nonNull).forEach(palette -> {
            unknown.addAll(palette.unknown());
            if (palette.fallback() != null) fallbacks.add(palette.fallback());
        });
        if (unknown.isEmpty()) return;
        warnAboutVein("not in this game, left out: " + String.join(", ", unknown)
                + (fallbacks.isEmpty() ? "" : " (a list with nothing left uses " + String.join(", ", fallbacks) + ")"));
    }

    private static String content(Vein vein) {
        Vein.Mix mix = vein.mix();
        if (mix == null) return "ore x" + number(vein.oreAmount()) + ", raw x" + number(vein.rawAmount());
        String content = percent(mix.ore()) + " ore, " + percent(mix.raw()) + " raw, "
                + percent(1 - mix.oreAndRaw()) + (vein.filler() == null ? " rock left" : " filler");
        if (mix.layout() == Vein.Layout.VANILLA) return content;
        return content + ", " + mix.layout().name().toLowerCase(Locale.ROOT) + " layout";
    }

    private static String percent(double share) {
        return number(Math.round(share * 1000) / 10.0) + "%";
    }

    /** "2" rather than "2.0", "0.5" as it is. */
    static String number(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    /** Two significant digits, written plainly: "120" or "0.058", never "1.2e+02". */
    static String rounded(double value) {
        if (!Double.isFinite(value) || value <= 0) return "0";
        return new BigDecimal(value).round(new MathContext(2)).stripTrailingZeros().toPlainString();
    }
}
