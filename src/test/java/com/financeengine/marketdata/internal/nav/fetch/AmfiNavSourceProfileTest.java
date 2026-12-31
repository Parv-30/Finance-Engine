package com.financeengine.marketdata.internal.nav.fetch;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.profile.NavDateFormat;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfile;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfiles;
import com.financeengine.marketdata.internal.nav.profile.Separator;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(30)
class AmfiNavSourceProfileTest {

    private static final String HEADER = "Scheme Code;ISIN Div Payout/ ISIN Growth;"
            + "ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset Value;Date";
    private static final String NEW_HEADER = "Code|Growth|Reinvestment|Name|Plan|Option|NAV|Date";
    private static final ReadingProfile.Columns COLUMNS = new ReadingProfile.Columns(1, 2, 3, 4, 5, 6, 7, 8);

    @TempDir
    private Path temp;
    private LocalPublisher publisher;
    private final List<ReadingProfile> stored = new ArrayList<>();

    @BeforeEach
    void startPublisher() throws IOException {
        publisher = new LocalPublisher();
    }

    @AfterEach
    void stopPublisher() {
        publisher.close();
    }

    @Test
    void readsAFileOfANewLayoutWithItsProfile() throws Exception {
        stored.add(new ReadingProfile(NavLayout.LATEST, NEW_HEADER, Separator.PIPE, NavDateFormat.ISO, COLUMNS));

        ParsedNavFile parsed = read(NavLayout.LATEST, NEW_HEADER, "900001|||A|P|O|5|2026-12-21");

        assertThat(parsed.rows()).singleElement().satisfies(row -> {
            assertThat(row.lineNumber()).isEqualTo(2);
            assertThat(row.date()).isEqualTo(LocalDate.of(2026, 12, 21));
        });
    }

    @Test
    void usesAProfileForItsOwnLayoutAndHeaderOnly() {
        stored.add(new ReadingProfile(NavLayout.HISTORY, NEW_HEADER, Separator.PIPE, NavDateFormat.ISO, COLUMNS));

        assertThatThrownBy(() -> read(NavLayout.LATEST, NEW_HEADER, "900001|||A|P|O|5|2026-12-21"))
                .isInstanceOf(PermanentStepException.class).hasMessageContaining("header line");
    }

    @Test
    void readsAnOldFileAsBeforeWhenAProfileHasItsHeader() throws Exception {
        String[] old = {HEADER, "900001;;;A;P;O;5;21-Dec-2026", "900002;;;B;P;O;6;2026-12-21"};
        ParsedNavFile before = read(NavLayout.LATEST, old);
        stored.add(new ReadingProfile(NavLayout.LATEST, HEADER, Separator.SEMICOLON, NavDateFormat.ISO, COLUMNS));

        assertThat(read(NavLayout.LATEST, old)).isEqualTo(before);
        assertThat(read(NavLayout.LATEST, HEADER, "900001;;;A;P;O;5;2026-12-22").rows())
                .singleElement().extracting(NavRow::date).isEqualTo(LocalDate.of(2026, 12, 22));
    }

    @Test
    void givesTheTextOfAStoredFileAsItIsWhateverProfilesThereAre() throws Exception {
        stored.add(new ReadingProfile(NavLayout.LATEST, NEW_HEADER, Separator.PIPE, NavDateFormat.ISO, COLUMNS));
        String text = NEW_HEADER + "\r\n900001|||Caf\u00e9|P|O|5|2026-12-21\n";
        AmfiNavSource source = source("/text", text);

        try (Reader reader = source.text(source.fetchLatest().path())) {
            StringWriter read = new StringWriter();
            reader.transferTo(read);
            assertThat(read.toString()).isEqualTo(text);
        }
    }

    @Test
    void refusesTheTextOfAFileThatIsGone() {
        assertThatThrownBy(() -> source("/none", "").text("gone.gz")).isInstanceOf(PermanentStepException.class);
    }

    private ParsedNavFile read(NavLayout layout, String... lines) throws Exception {
        String file = "/latest-" + publisher.requests().size();
        AmfiNavSource source = source(file, String.join("\n", lines));
        return source.read(layout, source.fetchLatest().path());
    }

    private AmfiNavSource source(String file, String content) {
        publisher.serve(file, 200, content.getBytes(UTF_8));
        AmfiSettings settings = new AmfiSettings(publisher.url(file), URI.create("http://127.0.0.1:1/none"),
                temp, 100_000, Duration.ofSeconds(10));
        return new AmfiNavSource(
                settings, Clock.fixed(Instant.parse("2026-12-23T06:00:00Z"), ZoneOffset.UTC), profiles());
    }

    private ReadingProfiles profiles() {
        return new ReadingProfiles() {
            @Override
            public Optional<ReadingProfile> find(NavLayout layout, String headerLine) {
                return stored.stream()
                        .filter(profile -> profile.layout() == layout && profile.headerLine().equals(headerLine))
                        .findFirst();
            }

            @Override
            public void add(ReadingProfile profile, UUID repairId) {
                stored.add(profile);
            }
        };
    }
}
