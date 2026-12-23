package dev.nottambok.gtnhaibot.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.nottambok.gtnhaibot.client.StorageMemory.ChestKey;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;

class StorageMemoryTest {

    private static final long NOW = 1_700_000_000_000L;
    private static final long MINUTE = 60_000L;

    @TempDir
    File dir;

    @Test
    void savedContentsLoadAsBelievedWithTheirNbt() throws Exception {
        File file = StorageMemory.fileFor(dir, "mp:play.example.org:25565");
        assertFalse(
            file.getName()
                .contains("example"));
        StorageMemory memory = new StorageMemory(file);
        ChestKey key = new ChestKey(0, 10, 64, -20);
        Map<StackKey, Integer> items = new LinkedHashMap<StackKey, Integer>();
        items.put(new StackKey("minecraft:stone", 0, ""), 12);
        items.put(new StackKey("gregtech:gt.metaitem.01", 32610, "{GT.ItemCharge:100L,}"), 1);
        memory.record(key, "minecraft:chest", items, NOW, true);
        memory.save();

        StorageMemory loaded = StorageMemory.load(file, NOW + MINUTE);
        StorageMemory.Chest chest = loaded.get(key);

        assertNotNull(chest);
        assertEquals(StorageMemory.State.BELIEVED, chest.state);
        assertEquals(items, chest.items);
        assertEquals("minecraft:chest", chest.block);
        assertEquals(NOW, chest.observedAt);
        assertFalse(new File(dir, file.getName() + ".tmp").exists());
    }

    @Test
    void aSweepKeepsChestsInUnloadedChunksAndDropsBrokenOnes() {
        StorageMemory memory = new StorageMemory(null);
        final ChestKey far = new ChestKey(0, 5000, 70, 5000);
        final ChestKey near = new ChestKey(0, 1, 64, 1);
        final ChestKey broken = new ChestKey(0, 2, 64, 1);
        ChestKey otherDimension = new ChestKey(-1, 2, 64, 1);
        memory.discover(far, "minecraft:chest");
        memory.discover(near, "minecraft:chest");
        memory.discover(broken, "minecraft:chest");
        memory.discover(otherDimension, "minecraft:chest");

        int removed = memory.sweep(0, new StorageMemory.BlockView() {

            @Override
            public boolean isLoaded(int x, int z) {
                return x != far.x;
            }

            @Override
            public boolean isChest(int x, int y, int z) {
                return x != broken.x;
            }
        });

        assertEquals(1, removed);
        assertNotNull(memory.get(far));
        assertNotNull(memory.get(near));
        assertNotNull(memory.get(otherDimension));
        assertNull(memory.get(broken));
    }

    @Test
    void malformedRecordsAreIgnored() throws Exception {
        File file = new File(dir, "storage.json");
        String good = "{\"dim\":0,\"x\":1,\"y\":64,\"z\":2,\"block\":\"minecraft:chest\",\"state\":\"VERIFIED\","
            + "\"items\":{\"minecraft:coal@0\":5},\"observedAt\":1,\"mismatchCount\":0,\"unreachableUntil\":0,"
            + "\"navFailures\":0}";
        String json = "{\"version\":1,\"chests\":[" + good
            + ",42"
            + ",{\"dim\":0,\"x\":3,\"y\":64,\"z\":2}"
            + ","
            + good.replace("\"y\":64", "\"y\":900")
            + ","
            + good.replace("\"x\":1", "\"x\":4")
                .replace("minecraft:coal@0", "minecraft:coal@zero")
            + ","
            + good.replace("\"x\":1", "\"x\":5")
                .replace("VERIFIED", "TRUSTED")
            + "]}";
        Files.write(file.toPath(), json.getBytes(StandardCharsets.UTF_8));

        StorageMemory loaded = StorageMemory.load(file, NOW);

        assertEquals(1, loaded.size());
        assertEquals(
            Integer.valueOf(5),
            loaded.get(new ChestKey(0, 1, 64, 2)).items.get(new StackKey("minecraft:coal", 0, "")));
    }

    @Test
    void unreachableChestsBackOffLongerEachTimeAndRecoverWhenOpened() throws Exception {
        File file = new File(dir, "storage.json");
        StorageMemory memory = new StorageMemory(file);
        ChestKey key = new ChestKey(0, 1, 64, 1);
        memory.discover(key, "minecraft:chest");

        memory.markUnreachable(key, NOW);
        assertEquals(NOW + 30 * MINUTE, memory.get(key).unreachableUntil);
        memory.markUnreachable(key, NOW);
        assertEquals(NOW + 120 * MINUTE, memory.get(key).unreachableUntil);
        memory.markUnreachable(key, NOW);
        memory.markUnreachable(key, NOW);
        assertEquals(NOW + 480 * MINUTE, memory.get(key).unreachableUntil);
        memory.save();
        assertTrue(
            StorageMemory.load(file, NOW)
                .get(key)
                .isUnreachable(NOW + 479 * MINUTE));

        memory.record(key, "minecraft:chest", new LinkedHashMap<StackKey, Integer>(), NOW, true);
        assertFalse(
            memory.get(key)
                .isUnreachable(NOW));
        assertEquals(0, memory.get(key).navFailures);
    }
}
