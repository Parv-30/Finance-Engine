package com.financeengine.filings.internal.document;

import com.financeengine.filings.api.InvalidDocumentException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.util.unit.DataSize;

/** The stored files, each named by the SHA-256 of its content. */
public class DocumentFiles {

    // Far longer than any request or copy takes, so a part file this old has been left behind.
    private static final Duration STALE = Duration.ofHours(1);

    private final Path directory;
    private final DataSize maxBytes;
    private final Clock clock;

    public DocumentFiles(Path directory, DataSize maxBytes, Clock clock) {
        this.directory = directory;
        this.maxBytes = maxBytes;
        this.clock = clock;
    }

    Path inbox() {
        return directory.resolve("inbox");
    }

    Path file(String sha256) {
        return directory.resolve(sha256);
    }

    /** Takes over a part file in the same directory. A kill leaves the whole file or none. */
    public void keep(Path part, String sha256) throws IOException {
        Path target = file(sha256);
        if (Files.exists(target)) {
            Files.delete(part);
        } else {
            Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
        }
    }

    /**
     * @return the SHA-256 under which the content is now stored
     * @throws InvalidDocumentException if the file is empty or too large
     */
    String copy(Path source) throws IOException {
        Files.createDirectories(directory);
        Path part = Files.createTempFile(directory, "inbox-", ".part");
        try {
            String sha256 = copyAndHash(source, part);
            keep(part, sha256);
            return sha256;
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /** Removes the part files that a killed download or copy left behind. */
    public void removeStale() throws IOException {
        Instant before = clock.instant().minus(STALE);
        try (DirectoryStream<Path> parts = Files.newDirectoryStream(directory, "{download,inbox}-*.part")) {
            for (Path part : parts) {
                if (Files.getLastModifiedTime(part).toInstant().isBefore(before)) {
                    Files.deleteIfExists(part);
                }
            }
        } catch (NoSuchFileException e) {
            // Nothing has been stored yet.
        }
    }

    private String copyAndHash(Path source, Path part) throws IOException {
        MessageDigest digest = sha256();
        long bytes = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS);
                OutputStream out = Files.newOutputStream(part)) {
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                bytes += read;
                if (bytes > maxBytes.toBytes()) {
                    throw new InvalidDocumentException("Larger than " + maxBytes);
                }
                digest.update(buffer, 0, read);
                out.write(buffer, 0, read);
            }
        }
        if (bytes == 0) {
            throw new InvalidDocumentException("The file is empty");
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
