package dev.drimoz.oreveintweaker;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A census kept by `census save`, for `census diff`. A small CSV file: the chunks counted, the dimension, then one
 * block per line.
 *
 * @param dimension null in the files of old versions, which did not have it
 */
record CensusSave(int chunks, @Nullable String dimension, Map<String, Long> totals) {
    private static final String CHUNKS = "loaded,";
    private static final String DIMENSION = "dimension,";

    static CensusSave of(CensusScan scan) {
        return new CensusSave(scan.loadedChunks(), scan.dimension(), scan.totals);
    }

    private static Path file(String name) {
        return CensusExport.folder().resolve("saved-" + name + ".csv");
    }

    void write(String name) throws IOException {
        StringBuilder text = new StringBuilder(CHUNKS).append(chunks).append('\n')
                .append(DIMENSION).append(dimension).append('\n');
        totals.forEach((block, count) -> text.append(block).append(',').append(count).append('\n'));
        Path file = file(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    /** @throws IOException also when the file is not a saved census any more */
    static CensusSave read(String name) throws IOException {
        Path file = file(name);
        List<String> lines = Files.readAllLines(file);
        try {
            int chunks = Integer.parseInt(lines.get(0).substring(CHUNKS.length()));
            if (chunks <= 0) throw new IOException(file + " says it counted no chunk");
            boolean hasDimension = lines.size() > 1 && lines.get(1).startsWith(DIMENSION);
            Map<String, Long> totals = new HashMap<>();
            for (String line : lines.subList(hasDimension ? 2 : 1, lines.size())) {
                int comma = line.lastIndexOf(',');
                totals.put(line.substring(0, comma), Long.parseLong(line.substring(comma + 1)));
            }
            return new CensusSave(chunks, hasDimension ? lines.get(1).substring(DIMENSION.length()) : null, totals);
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
            throw new IOException(file + " is not a saved census", e);
        }
    }

    double perChunk(String block) {
        return totals.getOrDefault(block, 0L) / (double) chunks;
    }
}
