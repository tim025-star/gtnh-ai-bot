package dev.nottambok.gtnhaibot.client.build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;

/** A line the player approved and the bot built in full: every block it put there, and where the line is loaded. */
public final class BuiltLine {

    private static final int MAX_PLACEMENTS = 1000;
    private static final int MAX_COORDINATE = 30000000;

    /** The id of the plan it was built from. */
    public final String id;
    public final int dimension;
    final List<Placement> placements;
    public final List<Station> stations;

    public BuiltLine(BuildPlan plan) {
        this(plan.id, plan.dimension, plan.placements, plan.stations);
    }

    private BuiltLine(String id, int dimension, List<Placement> placements, List<Station> stations) {
        this.id = id;
        this.dimension = dimension;
        this.placements = Collections.unmodifiableList(new ArrayList<Placement>(placements));
        this.stations = Collections.unmodifiableList(new ArrayList<Station>(stations));
    }

    /** The block the station is, or null. */
    Placement blockOf(Station station) {
        for (Placement placement : placements) if (placement.kind == Placement.Kind.STORAGE && placement.x == station.x
            && placement.y == station.y
            && placement.z == station.z) return placement;
        return null;
    }

    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("dimension", dimension);
        JsonArray blocks = new JsonArray();
        for (Placement placement : placements) {
            JsonObject block = position(placement.x, placement.y, placement.z);
            block.addProperty("kind", placement.kind.name());
            block.addProperty("item", placement.item.canonical());
            block.addProperty("facing", placement.facing);
            block.addProperty("outputSide", placement.outputSide);
            block.addProperty("side", placement.side);
            block.addProperty("purpose", placement.purpose);
            blocks.add(block);
        }
        json.add("placements", blocks);
        JsonArray places = new JsonArray();
        for (Station station : stations) {
            JsonObject place = position(station.x, station.y, station.z);
            place.addProperty("role", station.role.name());
            JsonObject rates = new JsonObject();
            for (Map.Entry<StackKey, Double> rate : station.perMinute.entrySet()) rates.addProperty(
                rate.getKey()
                    .canonical(),
                rate.getValue());
            place.add("perMinute", rates);
            places.add(place);
        }
        json.add("stations", places);
        return json;
    }

    /**
     * A line from disk, or null when any of it is malformed or not as the planner builds it from the pack's parts: the
     * bot never tends a line it knows only in part.
     */
    static BuiltLine fromJson(JsonElement element, Parts parts) {
        try {
            JsonObject json = element.getAsJsonObject();
            String id = json.get("id")
                .getAsString();
            JsonArray blocks = json.getAsJsonArray("placements");
            if (!id.matches("[A-Za-z0-9_-]{1,40}") || blocks.size() == 0 || blocks.size() > MAX_PLACEMENTS) return null;
            List<Placement> placements = new ArrayList<Placement>();
            for (JsonElement entry : blocks) {
                JsonObject block = entry.getAsJsonObject();
                int[] at = position(block);
                placements.add(
                    new Placement(
                        Placement.Kind.valueOf(
                            block.get("kind")
                                .getAsString()),
                        StackKey.parseCanonical(
                            block.get("item")
                                .getAsString()),
                        at[0],
                        at[1],
                        at[2],
                        side(block, "facing"),
                        side(block, "outputSide"),
                        side(block, "side"),
                        null,
                        block.get("purpose")
                            .getAsString()));
            }
            List<Station> stations = new ArrayList<Station>();
            for (JsonElement entry : json.getAsJsonArray("stations")) {
                JsonObject place = entry.getAsJsonObject();
                int[] at = position(place);
                Map<StackKey, Double> rates = new LinkedHashMap<StackKey, Double>();
                for (Map.Entry<String, JsonElement> rate : place.getAsJsonObject("perMinute")
                    .entrySet()) {
                    StackKey key = StackKey.parseCanonical(rate.getKey());
                    double perMinute = rate.getValue()
                        .getAsDouble();
                    if (key == null || !(perMinute >= 0.0D && perMinute <= Integer.MAX_VALUE)) return null;
                    rates.put(key, perMinute);
                }
                stations.add(
                    new Station(
                        Station.Role.valueOf(
                            place.get("role")
                                .getAsString()),
                        at[0],
                        at[1],
                        at[2],
                        rates));
            }
            BuiltLine line = new BuiltLine(
                id,
                json.get("dimension")
                    .getAsInt(),
                placements,
                stations);
            // The bot opens and fills only what it built as the line's storage.
            for (Station station : stations) {
                Placement block = line.blockOf(station);
                if (block == null || !parts.serves(station, block.item)) return null;
            }
            return line;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static JsonObject position(int x, int y, int z) {
        JsonObject json = new JsonObject();
        json.addProperty("x", x);
        json.addProperty("y", y);
        json.addProperty("z", z);
        return json;
    }

    private static int[] position(JsonObject json) {
        int[] at = { json.get("x")
            .getAsInt(),
            json.get("y")
                .getAsInt(),
            json.get("z")
                .getAsInt() };
        if (Math.abs((long) at[0]) > MAX_COORDINATE || Math.abs((long) at[2]) > MAX_COORDINATE
            || at[1] < 0
            || at[1] > 255) throw new IllegalArgumentException("out of the world");
        return at;
    }

    private static int side(JsonObject json, String name) {
        int side = json.get(name)
            .getAsInt();
        if (side < -1 || side > 5) throw new IllegalArgumentException("no side");
        return side;
    }
}
