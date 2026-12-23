package dev.drimoz.oreveintweaker;

import net.minecraftforge.common.ForgeConfigSpec;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * One of strip's two lists in the config. Forge's file watcher reads the config again after each save, and may read
 * it half-written: it then puts the list back to empty. So the list that was saved is kept here for a few seconds,
 * and saved again when the config lost it. Used on the server thread only.
 */
final class StripList {
    static final StripList KEEP = new StripList("keep", VeinConfig.STRIP_KEEP);
    static final StripList REMOVE = new StripList("remove", VeinConfig.STRIP_REMOVE);
    private static final int GUARD_TICKS = 100;
    private static final int CHECK_INTERVAL = 20;

    final String name;
    private final ForgeConfigSpec.ConfigValue<List<? extends String>> config;
    /** Null once the config is known to hold it. */
    @Nullable
    private List<String> saved;
    private int guardTicksLeft;

    private StripList(String name, ForgeConfigSpec.ConfigValue<List<? extends String>> config) {
        this.name = name;
        this.config = config;
    }

    /** A copy, which the caller can change. */
    List<String> entries() {
        return new ArrayList<>(saved != null ? saved : config.get());
    }

    void save(List<String> entries) {
        saved = List.copyOf(entries);
        guardTicksLeft = GUARD_TICKS;
        writeConfig();
    }

    private void writeConfig() {
        config.set(new ArrayList<>(saved));
        config.save();
    }

    void tick() {
        if (saved == null) return;
        guardTicksLeft--;
        if (guardTicksLeft % CHECK_INTERVAL != 0) return;
        if (!config.get().equals(saved)) writeConfig();
        if (guardTicksLeft == 0) saved = null;
    }

    void stopGuarding() {
        saved = null;
    }
}
