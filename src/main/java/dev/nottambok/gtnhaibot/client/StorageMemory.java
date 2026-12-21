package dev.nottambok.gtnhaibot.client;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;

/**
 * What the bot remembers about the chests of one server. Contents seen when the bot (or the player) last opened a
 * chest stay VERIFIED for this session; remembered contents from an earlier session are only BELIEVED until the chest
 * is
 * opened again. Chests are forgotten only when their chunk is loaded and the block there is no longer a chest.
 */
final class StorageMemory {

    enum State {
        /** Discovered but never opened: contents unknown. */
        UNSCANNED,
        /** Contents remembered from an earlier session; confirmed when the chest is next opened. */
        BELIEVED,
        /** Contents seen this session. */
        VERIFIED
    }

    /** The block world a sweep checks remembered chests against. */
    interface BlockView {

        boolean isLoaded(int x, int z);

        boolean isChest(int x, int y, int z);
    }

    static final int MAX_CHESTS = 4096;
    static final int MAX_ITEMS_PER_CHEST = 256;
    static final int MAX_ITEM_KEY_LENGTH = 2048;
    static final int MAX_BLOCK_LENGTH = 128;
    static final long MAX_FILE_BYTES = 16L * 1024L * 1024L;
    /** Back-off after the first, second, and any later failure to reach or open a chest. */
    static final long[] UNREACHABLE_BACKOFF_MS = { 30L * 60L * 1000L, 2L * 60L * 60L * 1000L, 8L * 60L * 60L * 1000L };

    private static final int FORMAT_VERSION = 1;
    private static final int MAX_COORDINATE = 30000000;
    private static final int MAX_NAV_FAILURES = 100;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final File file;
    private final Map<ChestKey, Chest> chests = new LinkedHashMap<ChestKey, Chest>();
    private boolean dirty;

    StorageMemory(File file) {
        this.file = file;
    }

    /** The memory file of a server, named by a hash so the address itself is never written to disk. */
    static File fileFor(File directory, String serverIdentity) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(serverIdentity.getBytes(UTF8));
            StringBuilder hex = new StringBuilder("gtnh-ai-bot-storage-");
            for (byte b : digest) hex.append(String.format("%02x", b & 0xff));
            return new File(
                directory,
                hex.append(".json")
                    .toString());
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    /** Loads a memory file; a missing, oversized, or unreadable file yields an empty memory. */
    static StorageMemory load(File file, long now) {
        StorageMemory memory = new StorageMemory(file);
        if (file == null || !file.isFile() || file.length() > MAX_FILE_BYTES) return memory;
        Reader in = null;
        try {
            in = new InputStreamReader(new FileInputStream(file), UTF8);
            JsonElement root = new JsonParser().parse(in);
            if (!root.isJsonObject()) return memory;
            JsonElement records = root.getAsJsonObject()
                .get("chests");
            if (records == null || !records.isJsonArray()) return memory;
            for (JsonElement record : records.getAsJsonArray()) {
                if (memory.chests.size() >= MAX_CHESTS) break;
                Chest chest = parseChest(record, now);
                if (chest != null) memory.chests.put(chest.key, chest);
            }
        } catch (Exception ignored) {
            memory.chests.clear();
        } finally {
            closeQuietly(in);
        }
        return memory;
    }

    /** A record from disk, or null when it is malformed or out of range. */
    private static Chest parseChest(JsonElement element, long now) {
        try {
            JsonObject json = element.getAsJsonObject();
            int dim = json.get("dim")
                .getAsInt();
            int x = json.get("x")
                .getAsInt();
            int y = json.get("y")
                .getAsInt();
            int z = json.get("z")
                .getAsInt();
            if (Math.abs(x) > MAX_COORDINATE || Math.abs(z) > MAX_COORDINATE || y < 0 || y > 255) return null;
            String block = json.get("block")
                .getAsString();
            if (block.length() == 0 || block.length() > MAX_BLOCK_LENGTH) return null;
            Chest chest = new Chest(new ChestKey(dim, x, y, z), block);
            State saved = State.valueOf(
                json.get("state")
                    .getAsString());
            JsonElement items = json.get("items");
            if (saved != State.UNSCANNED) {
                if (items == null || !items.isJsonObject()) return null;
                for (Map.Entry<String, JsonElement> item : items.getAsJsonObject()
                    .entrySet()) {
                    if (chest.items.size() >= MAX_ITEMS_PER_CHEST) return null;
                    StackKey key = parseKey(item.getKey());
                    int count = item.getValue()
                        .getAsInt();
                    if (key == null || count <= 0) return null;
                    chest.items.put(key, Integer.valueOf(count));
                }
                // Anything may have changed while the bot was away.
                chest.state = State.BELIEVED;
            }
            chest.observedAt = Math.max(
                0L,
                Math.min(
                    now,
                    json.get("observedAt")
                        .getAsLong()));
            chest.mismatchCount = Math.max(
                0,
                json.get("mismatchCount")
                    .getAsInt());
            chest.navFailures = Math.max(
                0,
                Math.min(
                    MAX_NAV_FAILURES,
                    json.get("navFailures")
                        .getAsInt()));
            long longest = UNREACHABLE_BACKOFF_MS[UNREACHABLE_BACKOFF_MS.length - 1];
            chest.unreachableUntil = Math.max(
                0L,
                Math.min(
                    now + longest,
                    json.get("unreachableUntil")
                        .getAsLong()));
            return chest;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    /** Parses {@link StackKey#canonical()}: {@code itemId@damage}, optionally followed by {@code #nbt}. */
    static StackKey parseKey(String canonical) {
        if (canonical == null || canonical.length() > MAX_ITEM_KEY_LENGTH) return null;
        int at = canonical.indexOf('@');
        if (at < 1) return null;
        int hash = canonical.indexOf('#', at);
        String damage = hash < 0 ? canonical.substring(at + 1) : canonical.substring(at + 1, hash);
        try {
            int value = Integer.parseInt(damage);
            if (value < Short.MIN_VALUE || value > Short.MAX_VALUE) return null;
            return new StackKey(canonical.substring(0, at), value, hash < 0 ? "" : canonical.substring(hash + 1));
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    /** Writes the memory to a temporary file and renames it over the old one, so a crash never leaves half a file. */
    void save() throws IOException {
        if (file == null) {
            dirty = false;
            return;
        }
        JsonArray records = new JsonArray();
        for (Chest chest : chests.values()) records.add(chest.toJson());
        JsonObject root = new JsonObject();
        root.addProperty("version", FORMAT_VERSION);
        root.add("chests", records);
        File directory = file.getAbsoluteFile()
            .getParentFile();
        if (directory != null && !directory.isDirectory() && !directory.mkdirs())
            throw new IOException("Cannot create " + directory);
        File temp = new File(directory, file.getName() + ".tmp");
        Writer out = new OutputStreamWriter(new FileOutputStream(temp), UTF8);
        try {
            out.write(root.toString());
        } finally {
            out.close();
        }
        try {
            Files.move(
                temp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        dirty = false;
    }

    void saveIfDirty() {
        if (!dirty) return;
        try {
            save();
        } catch (IOException ex) {
            System.out.println("[GTNH AI Bot] Could not save storage memory: " + ex.getMessage());
        }
    }

    Chest get(ChestKey key) {
        return chests.get(key);
    }

    Collection<Chest> all() {
        return Collections.unmodifiableCollection(chests.values());
    }

    /** Remembers a chest seen in the world; a different chest block at the same place has unknown contents. */
    void discover(ChestKey key, String block) {
        Chest chest = chests.get(key);
        if (chest != null) {
            if (chest.block.equals(block)) return;
            chest.block = block;
            chest.items.clear();
            chest.state = State.UNSCANNED;
            dirty = true;
            return;
        }
        if (chests.size() >= MAX_CHESTS || block.length() > MAX_BLOCK_LENGTH) return;
        chests.put(key, new Chest(key, block));
        dirty = true;
    }

    void forget(ChestKey key) {
        if (chests.remove(key) != null) dirty = true;
    }

    /**
     * Records the contents of an open chest. With {@code compare}, a difference from known contents counts as a
     * mismatch, and the return value says whether there was one; without it the change is the bot's own transfer.
     */
    boolean record(ChestKey key, String block, Map<StackKey, Integer> items, long now, boolean compare) {
        Chest chest = chests.get(key);
        if (chest == null) {
            if (chests.size() >= MAX_CHESTS) return false;
            chest = new Chest(key, block);
            chests.put(key, chest);
        }
        boolean mismatch = compare && chest.state != State.UNSCANNED && !chest.items.equals(items);
        if (mismatch) chest.mismatchCount++;
        chest.block = block;
        chest.items.clear();
        for (Map.Entry<StackKey, Integer> item : items.entrySet()) {
            if (chest.items.size() >= MAX_ITEMS_PER_CHEST) break;
            if (item.getKey()
                .canonical()
                .length() <= MAX_ITEM_KEY_LENGTH) chest.items.put(item.getKey(), item.getValue());
        }
        chest.state = State.VERIFIED;
        chest.observedAt = now;
        chest.unreachableUntil = 0L;
        chest.navFailures = 0;
        dirty = true;
        return mismatch;
    }

    /** Backs off from a chest the bot could not reach or open: 30 minutes, then 2 hours, then 8 hours. */
    void markUnreachable(ChestKey key, long now) {
        Chest chest = chests.get(key);
        if (chest == null) return;
        chest.navFailures = Math.min(MAX_NAV_FAILURES, chest.navFailures + 1);
        chest.unreachableUntil = now
            + UNREACHABLE_BACKOFF_MS[Math.min(chest.navFailures, UNREACHABLE_BACKOFF_MS.length) - 1];
        dirty = true;
    }

    /**
     * Forgets the chests of one dimension whose chunk is loaded and whose block is no longer a chest; chests in
     * unloaded chunks are kept as they were.
     */
    int sweep(int dim, BlockView view) {
        int removed = 0;
        Iterator<Chest> it = chests.values()
            .iterator();
        while (it.hasNext()) {
            ChestKey key = it.next().key;
            if (key.dim != dim || !view.isLoaded(key.x, key.z) || view.isChest(key.x, key.y, key.z)) continue;
            it.remove();
            removed++;
        }
        if (removed > 0) dirty = true;
        return removed;
    }

    /** Counts of verified, believed, and currently unreachable chests. */
    JsonObject summaryJson(long now) {
        int verified = 0, believed = 0, unreachable = 0;
        for (Chest chest : chests.values()) {
            if (chest.state == State.VERIFIED) verified++;
            if (chest.state == State.BELIEVED) believed++;
            if (chest.isUnreachable(now)) unreachable++;
        }
        JsonObject json = new JsonObject();
        json.addProperty("verified", verified);
        json.addProperty("believed", believed);
        json.addProperty("unreachable", unreachable);
        return json;
    }

    int size() {
        return chests.size();
    }

    private static void closeQuietly(Reader in) {
        try {
            if (in != null) in.close();
        } catch (IOException ignored) {}
    }

    static final class ChestKey {

        final int dim;
        final int x;
        final int y;
        final int z;

        ChestKey(int dim, int x, int y, int z) {
            this.dim = dim;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ChestKey)) return false;
            ChestKey c = (ChestKey) o;
            return dim == c.dim && x == c.x && y == c.y && z == c.z;
        }

        @Override
        public int hashCode() {
            int h = dim;
            h = 31 * h + x;
            h = 31 * h + y;
            h = 31 * h + z;
            return h;
        }
    }

    static final class Chest {

        final ChestKey key;
        String block;
        final Map<StackKey, Integer> items = new LinkedHashMap<StackKey, Integer>();
        /** Wall-clock milliseconds when the contents were last seen; 0 if never. */
        long observedAt;
        State state = State.UNSCANNED;
        int mismatchCount;
        long unreachableUntil;
        int navFailures;

        private Chest(ChestKey key, String block) {
            this.key = key;
            this.block = block;
        }

        boolean knowsContents() {
            return state != State.UNSCANNED;
        }

        boolean isUnreachable(long now) {
            return unreachableUntil > now;
        }

        private JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("dim", key.dim);
            json.addProperty("x", key.x);
            json.addProperty("y", key.y);
            json.addProperty("z", key.z);
            json.addProperty("block", block);
            json.addProperty("state", state.name());
            JsonObject contents = new JsonObject();
            for (Map.Entry<StackKey, Integer> item : items.entrySet()) contents.addProperty(
                item.getKey()
                    .canonical(),
                item.getValue());
            json.add("items", contents);
            json.addProperty("observedAt", observedAt);
            json.addProperty("mismatchCount", mismatchCount);
            json.addProperty("unreachableUntil", unreachableUntil);
            json.addProperty("navFailures", navFailures);
            return json;
        }
    }
}
