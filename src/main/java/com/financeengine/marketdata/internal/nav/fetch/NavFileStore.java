package com.financeengine.marketdata.internal.nav.fetch;

import com.financeengine.engine.api.PermanentStepException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Raw files, gzip compressed, each named by the SHA-256 of its uncompressed content. */
class NavFileStore {

    private final Path directory;

    NavFileStore(Path directory) {
        this.directory = directory;
    }

    /** @param path relative to the directory, so that the directory can be moved */
    record Stored(String sha256, String path, long sizeBytes) {
    }

    /** The file appears under its name only once it is complete and on the disk. */
    Stored save(InputStream content) throws IOException {
        Files.createDirectories(directory);
        Path partial = Files.createTempFile(directory, "download-", ".part");
        try {
            DigestInputStream hashed = new DigestInputStream(content, sha256());
            long size = compress(hashed, partial);
            String sha256 = HexFormat.of().formatHex(hashed.getMessageDigest().digest());
            String name = sha256 + ".gz";
            Files.move(partial, directory.resolve(name),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return new Stored(sha256, name, size);
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    InputStream open(String path) throws IOException {
        try {
            return new GZIPInputStream(Files.newInputStream(directory.resolve(path)));
        } catch (NoSuchFileException e) {
            throw new PermanentStepException("The stored NAV file " + path + " is missing");
        }
    }

    private static long compress(InputStream content, Path target) throws IOException {
        try (FileChannel file = FileChannel.open(target, StandardOpenOption.WRITE);
                GZIPOutputStream gzip = new GZIPOutputStream(Channels.newOutputStream(file))) {
            long size = content.transferTo(gzip);
            gzip.finish();
            file.force(true);
            return size;
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }
}
