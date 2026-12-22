package com.embedlab.workspace.io;

import com.embedlab.workspace.model.Practical;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Reads and writes {@code .embl} practical files: a ZIP containing {@code practical.json}
 * (the whole {@link Practical}) and an optional {@code thumbnail.png} for the recent-files list.
 */
public final class PracticalIO {
    public static final String EXTENSION = ".embl";
    private static final String ENTRY_JSON = "practical.json";
    private static final String ENTRY_THUMB = "thumbnail.png";
    private static final String ENTRY_MIME = "mimetype";
    private static final String MIME = "application/x-embedlab-practical";

    private PracticalIO() {}

    /** Loaded practical plus its thumbnail (may be null). */
    public record Loaded(Practical practical, byte[] thumbnail, Migration.Report migration) {
        public Loaded(Practical practical, byte[] thumbnail) { this(practical, thumbnail, Migration.check(practical, false)); }
    }

    public static void save(Practical p, Path file, byte[] thumbnailPng) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".saving");
        p.touch();
        try (OutputStream os = Files.newOutputStream(tmp); ZipOutputStream zip = new ZipOutputStream(os)) {
            zip.putNextEntry(new ZipEntry(ENTRY_MIME));
            zip.write(MIME.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry(ENTRY_JSON));
            zip.write(Json.MAPPER.writeValueAsBytes(p));
            zip.closeEntry();
            if (thumbnailPng != null && thumbnailPng.length > 0) {
                zip.putNextEntry(new ZipEntry(ENTRY_THUMB));
                zip.write(thumbnailPng);
                zip.closeEntry();
            }
        }
        Json.moveAtomic(tmp, file);
    }

    public static Loaded load(Path file) throws IOException {
        Practical p = null;
        byte[] thumb = null;
        boolean pinned = false;
        try (InputStream is = Files.newInputStream(file); ZipInputStream zip = new ZipInputStream(is)) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                switch (e.getName()) {
                    case ENTRY_JSON -> {
                        var tree = Json.MAPPER.readTree(readAll(zip));
                        pinned = tree.has("pinnedRuns") && tree.get("pinnedRuns").size() > 0;
                        p = Json.MAPPER.treeToValue(tree, Practical.class);
                    }
                    case ENTRY_THUMB -> thumb = readAll(zip);
                    default -> { /* ignore unknown entries for forward compatibility */ }
                }
            }
        } catch (java.util.zip.ZipException ze) {
            throw new IOException("'" + file.getFileName() + "' is not a valid EmbedLab practical file.", ze);
        }
        if (p == null) throw new IOException("'" + file.getFileName() + "' does not contain a practical.");
        if (p.formatVersion > Practical.FORMAT_VERSION)
            throw new IOException("This practical was saved by a newer version of EmbedLab Studio (format "
                    + p.formatVersion + "). Please update the app.");
        return new Loaded(p, thumb, Migration.check(p, pinned));
    }

    /** Read just the thumbnail (for the recent-files list) without parsing the practical. */
    public static byte[] readThumbnail(Path file) {
        try (InputStream is = Files.newInputStream(file); ZipInputStream zip = new ZipInputStream(is)) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) if (e.getName().equals(ENTRY_THUMB)) return readAll(zip);
        } catch (IOException ignored) { /* no thumbnail */ }
        return null;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        in.transferTo(bos);
        return bos.toByteArray();
    }

    /** Ensure the file name ends with .embl. */
    public static Path withExtension(Path file) {
        String n = file.getFileName().toString();
        return n.toLowerCase(java.util.Locale.ROOT).endsWith(EXTENSION) ? file : file.resolveSibling(n + EXTENSION);
    }

    /** A safe file name derived from a practical title. */
    public static String suggestedFileName(String title) {
        String s = title == null ? "" : title.trim().replaceAll("[\\\\/:*?\"<>|]+", "_");
        if (s.isEmpty()) s = "practical";
        if (s.length() > 80) s = s.substring(0, 80);
        return s + EXTENSION;
    }
}
