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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** What the bot keeps on disk about one server, as a JSON object. */
public final class JsonFile {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private JsonFile() {}

    /** The file of a server, named by a hash so the address itself is never written to disk. */
    static File of(File directory, String prefix, String serverIdentity) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(serverIdentity.getBytes(UTF8));
            StringBuilder hex = new StringBuilder(prefix);
            for (byte b : digest) hex.append(String.format("%02x", b & 0xff));
            return new File(
                directory,
                hex.append(".json")
                    .toString());
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    /** The file's object, or null when it is missing, oversized, or unreadable. */
    public static JsonObject read(File file, long maxBytes) {
        if (file == null || !file.isFile() || file.length() > maxBytes) return null;
        try (Reader in = new InputStreamReader(new FileInputStream(file), UTF8)) {
            JsonElement root = new JsonParser().parse(in);
            return root.isJsonObject() ? root.getAsJsonObject() : null;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Writes to a temporary file and renames it over the old one, so a crash never leaves half a file. */
    public static void write(File file, JsonObject root) throws IOException {
        File directory = file.getAbsoluteFile()
            .getParentFile();
        if (directory != null && !directory.isDirectory() && !directory.mkdirs())
            throw new IOException("Cannot create " + directory);
        File temp = new File(directory, file.getName() + ".tmp");
        try (Writer out = new OutputStreamWriter(new FileOutputStream(temp), UTF8)) {
            out.write(root.toString());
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
    }
}
