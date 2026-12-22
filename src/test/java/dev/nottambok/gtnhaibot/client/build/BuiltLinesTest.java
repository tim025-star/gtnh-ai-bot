package dev.nottambok.gtnhaibot.client.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

import dev.nottambok.gtnhaibot.client.build.Placement.Kind;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;

class BuiltLinesTest {

    private static final StackKey PLATE = new StackKey("test:plate", 7, "{a:1}");
    private static final Parts PARTS = new Parts(
        new StackKey("minecraft:chest", 0, ""),
        Collections.singletonMap(1, new StackKey("test:machine", 9232, "")),
        new StackKey("test:machine", 130, ""),
        null,
        null,
        null,
        null,
        null,
        null,
        null);

    @TempDir
    File directory;

    @Test
    void remembersALineAcrossRestartsUntilItIsForgotten() throws Exception {
        File file = new File(directory, "lines.json");
        BuiltLine line = line();
        new BuiltLines(file, PARTS).add(line);

        BuiltLines loaded = new BuiltLines(file, PARTS);
        assertEquals(
            line.toJson(),
            loaded.get("plan-1")
                .toJson());
        assertTrue(loaded.isStation(-1, 5, 64, 6));
        assertFalse(loaded.isStation(0, 5, 64, 6));
        // Made a double chest, the output is remembered by whichever half is lower.
        assertTrue(loaded.isStation(-1, 4, 64, 6));
        assertTrue(loaded.isStation(-1, 5, 64, 5));
        assertFalse(loaded.isStation(-1, 6, 64, 6));

        loaded.forget("plan-1");
        assertNull(new BuiltLines(file, PARTS).get("plan-1"));
    }

    @Test
    void doesNotTendWhatTheLineNeverStored() {
        JsonObject moved = line().toJson();
        moved.getAsJsonArray("stations")
            .get(0)
            .getAsJsonObject()
            .addProperty("x", 6);
        assertNull(BuiltLine.fromJson(moved, PARTS));

        JsonObject unknown = line().toJson();
        unknown.getAsJsonArray("placements")
            .get(1)
            .getAsJsonObject()
            .addProperty("kind", "NUKE");
        assertNull(BuiltLine.fromJson(unknown, PARTS));
    }

    @Test
    void opensOnlyTheKindOfBlockThePlannerPutsInForTheRole() {
        assertNull(BuiltLine.fromJson(withStation("OUTPUT", "test:safe@0"), PARTS));
        assertNull(BuiltLine.fromJson(withStation("OUTPUT", "test:machine@9232"), PARTS));
        assertNull(BuiltLine.fromJson(withStation("INPUT", "minecraft:chest@0"), PARTS));
        assertNull(BuiltLine.fromJson(withStation("FUEL", "test:machine@9232"), PARTS));
        assertNotNull(BuiltLine.fromJson(withStation("INPUT", "test:machine@9232"), PARTS));
    }

    private static JsonObject withStation(String role, String block) {
        JsonObject json = line().toJson();
        json.getAsJsonArray("placements")
            .get(1)
            .getAsJsonObject()
            .addProperty("item", block);
        json.getAsJsonArray("stations")
            .get(0)
            .getAsJsonObject()
            .addProperty("role", role);
        return json;
    }

    private static BuiltLine line() {
        return new BuiltLine(
            new BuildPlan(
                "plan-1",
                -1,
                0,
                64,
                0,
                9,
                67,
                9,
                Arrays.asList(
                    new Placement(Kind.MACHINE, new StackKey("test:machine", 1, ""), 5, 64, 5, 2, 3, -1, null, "press"),
                    new Placement(
                        Kind.STORAGE,
                        new StackKey("minecraft:chest", 0, ""),
                        5,
                        64,
                        6,
                        2,
                        -1,
                        -1,
                        null,
                        "output")),
                Collections.<StackKey, Integer>emptyMap(),
                Collections.<String>emptyList(),
                Arrays.asList(new Station(Station.Role.OUTPUT, 5, 64, 6, Collections.singletonMap(PLATE, 2.5D))),
                ""));
    }
}
