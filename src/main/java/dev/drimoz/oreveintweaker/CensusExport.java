package dev.drimoz.oreveintweaker;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * The files of `census export`: a web page that needs nothing else, and two CSV files for a spreadsheet, one row per
 * height and one row per block and chunk.
 *
 * @param heightTable the content of the first CSV file, for the button that copies it
 */
record CensusExport(Path page, String heightTable) {
    /** Past this many cells, the maps of every ore would make the page too heavy. */
    private static final int MAX_MAP_CELLS = 400_000;
    // The page's data goes between these two marks of the template. Not up to the end of a line: a checkout on Windows
    // changes those, which once made every export fail.
    private static final String DATA_START = "/*DATA*/";
    private static final String DATA_END = "/*END*/";

    static Path folder() {
        return VeinFiles.configFolder().resolve("census");
    }

    /** @param scan a detailed one */
    static CensusExport write(CensusScan scan) throws IOException {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String prefix = "census-" + scan.dimension().replaceAll("[:/]", "_") + "-" + date;
        String heightTable = heightTable(scan);
        Path page = folder().resolve(prefix + ".html");
        Files.createDirectories(folder());
        Files.writeString(folder().resolve(prefix + "-by-height.csv"), heightTable);
        Files.writeString(folder().resolve(prefix + "-by-chunk.csv"), chunkTable(scan));
        Files.writeString(folder().resolve(prefix + "-info.txt"), info(scan, date));
        Files.writeString(page, page(scan, date));
        return new CensusExport(page, heightTable);
    }

    /** One column per block, one row per Y from the top. The heights that hold nothing are left out. */
    private static String heightTable(CensusScan scan) {
        StringBuilder table = new StringBuilder("y");
        scan.countsByY.keySet().forEach(name -> table.append(',').append(name));
        table.append('\n');
        for (int i = scan.level.getHeight() - 1; i >= 0; i--) {
            int index = i;
            if (scan.countsByY.values().stream().allMatch(counts -> counts[index] == 0)) continue;
            table.append(scan.level.getMinBuildHeight() + i);
            scan.countsByY.values().forEach(counts -> table.append(',').append(counts[index]));
            table.append('\n');
        }
        return table.toString();
    }

    private static String chunkTable(CensusScan scan) {
        StringBuilder table = new StringBuilder("chunk_x,chunk_z,block,count\n");
        for (CensusScan.ChunkCounts chunk : scan.chunks) {
            chunk.counts().forEach((name, count) -> table.append(chunk.x()).append(',').append(chunk.z()).append(',')
                    .append(name).append(',').append(count).append('\n'));
        }
        return table.toString();
    }

    /** What the files are about, for when they are opened weeks later. */
    private static String info(CensusScan scan, String date) {
        return "dimension: " + scan.dimension()
                + "\nseed: " + scan.level.getSeed()
                + "\ncenter chunk: " + scan.center.x + " " + scan.center.z
                + "\nradius: " + scan.radius + " chunks"
                + "\nchunks counted: " + scan.loadedChunks()
                + "\ndate: " + date + "\n";
    }

    // ---- The web page ----

    private static String page(CensusScan scan, String date) throws IOException {
        String template;
        try (InputStream in = CensusExport.class.getResourceAsStream("/census.html")) {
            if (in == null) throw new IOException("census.html is missing from the mod");
            template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        int start = template.indexOf(DATA_START);
        int end = template.indexOf(DATA_END, start);
        if (start < 0 || end < 0) throw new IOException("census.html has lost its data markers");
        // The page's script would stop at a "</script>" in the data.
        String data = data(scan, date).toString().replace("</", "<\\/");
        return template.substring(0, start) + data + template.substring(end + DATA_END.length());
    }

    private static JsonObject data(CensusScan scan, String date) {
        JsonObject data = new JsonObject();
        data.addProperty("dimension", scan.dimension());
        // As text: a seed has more digits than a number of JavaScript.
        data.addProperty("seed", String.valueOf(scan.level.getSeed()));
        JsonArray center = new JsonArray();
        center.add(scan.center.x);
        center.add(scan.center.z);
        data.add("center", center);
        data.addProperty("radius", scan.radius);
        data.addProperty("loaded", scan.loadedChunks());
        data.addProperty("side", scan.side());
        data.addProperty("minY", scan.level.getMinBuildHeight());
        data.addProperty("height", scan.level.getHeight());
        data.addProperty("date", date);
        data.add("i18n", texts());

        Map<String, int[]> maps = maps(scan);
        JsonArray blocks = new JsonArray();
        for (CensusScan.BlockCount block : scan.ranked()) blocks.add(blockData(scan, block, maps.get(block.name())));
        data.add("ores", blocks);
        return data;
    }

    /** Every language: the browser knows the reader's, who may not be the player. */
    private static JsonObject texts() {
        JsonObject languages = new JsonObject();
        for (String code : Lang.CODES) {
            JsonObject texts = new JsonObject();
            Lang.page(code).forEach(texts::addProperty);
            languages.add(code, texts);
        }
        return languages;
    }

    /** Per block, its count in each chunk of the area, row by row. */
    private static Map<String, int[]> maps(CensusScan scan) {
        int side = scan.side();
        if ((long) side * side * scan.totals.size() > MAX_MAP_CELLS) return Map.of();
        Map<String, int[]> maps = new HashMap<>();
        for (CensusScan.ChunkCounts chunk : scan.chunks) {
            int cell = (chunk.x() - scan.center.x + scan.radius) * side + chunk.z() - scan.center.z + scan.radius;
            chunk.counts().forEach((name, count) -> maps.computeIfAbsent(name, n -> new int[side * side])[cell] = count.intValue());
        }
        return maps;
    }

    private static JsonObject blockData(CensusScan scan, CensusScan.BlockCount block, int @Nullable [] map) {
        String name = block.name();
        JsonObject data = new JsonObject();
        data.addProperty("id", name);
        data.addProperty("mod", CensusScan.modOf(name));
        data.addProperty("ore", scan.ores.contains(name));
        data.addProperty("total", block.count());
        String family = scan.families.get(name);
        if (family != null) data.addProperty("fam", family);

        // Only the heights between its lowest and its highest block.
        long[] counts = scan.countsByY.get(name);
        int first = 0, last = counts.length - 1;
        while (first < last && counts[first] == 0) first++;
        while (last > first && counts[last] == 0) last--;
        JsonArray byY = new JsonArray();
        for (int i = first; i <= last; i++) byY.add(counts[i]);
        data.addProperty("y0", scan.level.getMinBuildHeight() + first);
        data.add("y", byY);

        if (map != null) {
            JsonArray grid = new JsonArray();
            for (int count : map) grid.add(count);
            data.add("grid", grid);
        }
        return data;
    }
}
