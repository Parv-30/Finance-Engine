package com.financeengine.marketdata.internal.price;

import com.financeengine.marketdata.api.ActionNotAllowedException;
import com.financeengine.marketdata.api.ActionNotFoundException;
import com.financeengine.marketdata.api.CorporateAction;
import com.financeengine.marketdata.api.NewCorporateAction;
import com.financeengine.marketdata.api.PriceAdmin;
import com.financeengine.marketdata.api.PriceFileResult;
import com.financeengine.marketdata.api.PriceImport;
import com.financeengine.marketdata.api.Resolution;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.transaction.support.TransactionOperations;

final class JdbcPriceAdmin implements PriceAdmin {

    private final PriceStore store;
    private final TransactionOperations transaction;
    private final PriceProperties properties;
    private final Clock clock;
    private final PriceFileReader reader;

    JdbcPriceAdmin(PriceStore store, TransactionOperations transaction, PriceProperties properties, Clock clock,
            PriceFileReader reader) {
        this.store = store;
        this.transaction = transaction;
        this.properties = properties;
        this.clock = clock;
        this.reader = reader;
    }

    @Override
    public PriceImport importInbox() {
        return new PriceImport(inboxFiles().stream().map(this::importFile).toList());
    }

    @Override
    public List<CorporateAction> actions(List<String> isins) {
        return store.actions(isins);
    }

    @Override
    public CorporateAction addAction(NewCorporateAction action) {
        ActionChecks.check(action);
        return transaction.execute(status -> store.addAction(action, clock.instant())
                .map(id -> store.action(id).orElseThrow())
                .orElseGet(() -> recorded(action)));
    }

    @Override
    public CorporateAction cancelAction(long id) {
        return transaction.execute(status -> {
            store.cancel(id, clock.instant());
            return store.action(id).orElseThrow(() -> new ActionNotFoundException(id));
        });
    }

    private CorporateAction recorded(NewCorporateAction action) {
        return store.actionInForce(action.isin(), action.exDate(), action.kind())
                .filter(found -> isSame(found, action))
                .orElseThrow(() -> new ActionNotAllowedException("A different " + action.kind()
                        + " is recorded for this ISIN and date; cancel it first"));
    }

    private static boolean isSame(CorporateAction recorded, NewCorporateAction action) {
        return isSame(recorded.ratioFrom(), action.ratioFrom()) && isSame(recorded.ratioTo(), action.ratioTo())
                && isSame(recorded.factor(), action.factor()) && Objects.equals(recorded.newIsin(), action.newIsin())
                && recorded.sourceUrl().equals(action.sourceUrl());
    }

    private static boolean isSame(BigDecimal first, BigDecimal second) {
        return first == null || second == null ? first == second : first.compareTo(second) == 0;
    }

    private List<Path> inboxFiles() {
        Path inbox = properties.inboxDir();
        if (!Files.isDirectory(inbox)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(inbox)) {
            return files.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    .filter(file -> name(file).toLowerCase(Locale.ROOT).endsWith(".csv"))
                    .sorted(Comparator.comparing(JdbcPriceAdmin::name))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("The price inbox could not be listed", e);
        }
    }

    private PriceFileResult importFile(Path file) {
        Instant now = clock.instant();
        byte[] content;
        ReadPrices read;
        try (InputStream in = Files.newInputStream(file)) {
            content = in.readNBytes(PriceFileReader.MAX_BYTES + 1);
            read = reader.read(content, LocalDate.ofInstant(now, properties.zone()));
        } catch (IOException e) {
            return new PriceFileResult(name(file), 0, 0, 0, "the file could not be read");
        } catch (PriceFileRejectedException e) {
            return new PriceFileResult(name(file), 0, 0, 0, e.getMessage());
        }
        String sha256 = sha256(content);
        return transaction.execute(status -> store(name(file), sha256, read, now));
    }

    private PriceFileResult store(String fileName, String sha256, ReadPrices read, Instant now) {
        store.lockHeld();
        int stored = 0;
        int unchanged = 0;
        int held = read.held().size();
        read.held().forEach(line -> store.hold(line, sha256, fileName, null, now));
        for (PriceRow row : read.rows()) {
            Optional<StoredPrice> current = store.stored(row.isin(), row.date());
            if (current.isEmpty()) {
                store.addPrice(row, sha256, now);
                stored++;
            } else if (current.get().close().compareTo(row.close()) == 0) {
                unchanged++;
            } else if (isTurnedDown(row)) {
                // Kept out of the open rows, but on record so that the owner can still go back to it.
                store.hold(HeldPriceLine.of(row, HeldPriceLine.DIFFERS_FROM_STORED), sha256, fileName,
                        Resolution.REJECTED, now);
                unchanged++;
            } else {
                store.hold(HeldPriceLine.of(row, HeldPriceLine.DIFFERS_FROM_STORED), sha256, fileName, null, now);
                held++;
            }
        }
        return new PriceFileResult(fileName, stored, unchanged, held, null);
    }

    private boolean isTurnedDown(PriceRow row) {
        return store.turnedDown(row.isin(), row.date()).stream().anyMatch(value -> value.compareTo(row.close()) == 0);
    }

    private static String name(Path file) {
        return file.getFileName().toString();
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
