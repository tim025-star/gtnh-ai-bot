package dev.nottambok.gtnhaibot.client.build;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.nottambok.gtnhaibot.client.JsonFile;

/**
 * The lines the bot has built on one server, kept on disk so it can go on tending them after a restart. Only a build
 * that finished adds one, so a line that was never approved or is only part built is not among them. The file says
 * where
 * a line was; whether it still stands is checked in the world each time.
 */
public final class BuiltLines {

    private static final int MAX_LINES = 64;
    private static final long MAX_FILE_BYTES = 16L * 1024L * 1024L;

    private final File file;
    private final Map<String, BuiltLine> lines = new LinkedHashMap<String, BuiltLine>();

    /**
     * Loads the lines of the file that the pack's parts make up; without a file, they last only as long as the game.
     */
    public BuiltLines(File file, Parts parts) {
        this.file = file;
        JsonObject root = JsonFile.read(file, MAX_FILE_BYTES);
        JsonElement records = root == null ? null : root.get("lines");
        if (parts == null || records == null || !records.isJsonArray()) return;
        for (JsonElement record : records.getAsJsonArray()) {
            BuiltLine line = BuiltLine.fromJson(record, parts);
            if (line != null && lines.size() < MAX_LINES) lines.put(line.id, line);
        }
    }

    /** Adds a finished line; the oldest goes when there are too many. */
    public synchronized void add(BuiltLine line) throws IOException {
        lines.remove(line.id);
        Iterator<BuiltLine> oldest = lines.values()
            .iterator();
        while (lines.size() >= MAX_LINES) {
            oldest.next();
            oldest.remove();
        }
        lines.put(line.id, line);
        save();
    }

    public synchronized void forget(String id) throws IOException {
        if (lines.remove(id) != null) save();
    }

    public synchronized BuiltLine get(String id) {
        return lines.get(id);
    }

    public synchronized List<BuiltLine> all() {
        return new ArrayList<BuiltLine>(lines.values());
    }

    /**
     * Whether the chest is where a line takes something in or puts it out, so nothing else is stored there. A double
     * chest goes by its half with the lower x or z, so one just below an output chest counts as sharing it.
     */
    public synchronized boolean isStation(int dimension, int x, int y, int z) {
        for (BuiltLine line : lines.values()) {
            if (line.dimension != dimension) continue;
            for (Station station : line.stations) {
                int dx = station.x - x, dz = station.z - z;
                if (station.y == y && (dx == 0 && dz == 0
                    || station.role == Station.Role.OUTPUT && (dx == 1 && dz == 0 || dx == 0 && dz == 1))) return true;
            }
        }
        return false;
    }

    private void save() throws IOException {
        if (file == null) return;
        JsonArray records = new JsonArray();
        for (BuiltLine line : lines.values()) records.add(line.toJson());
        JsonObject root = new JsonObject();
        root.add("lines", records);
        JsonFile.write(file, root);
    }
}
