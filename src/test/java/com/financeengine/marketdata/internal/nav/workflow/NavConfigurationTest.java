package com.financeengine.marketdata.internal.nav.workflow;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.profile.NavDateFormat;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfile;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfiles;
import com.financeengine.marketdata.internal.nav.profile.Separator;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NavConfigurationTest {

    @TempDir
    private Path cache;

    @Test
    void theApplicationsSourceReadsWithTheStoredProfiles() throws IOException {
        String header = "Code|Growth|Reinvestment|Name|Plan|Option|NAV|Date";
        ReadingProfiles profiles = mock(ReadingProfiles.class);
        when(profiles.find(NavLayout.LATEST, header)).thenReturn(Optional.of(new ReadingProfile(
                NavLayout.LATEST, header, Separator.PIPE, NavDateFormat.ISO,
                new ReadingProfile.Columns(1, 2, 3, 4, 5, 6, 7, 8))));
        try (OutputStream file = new GZIPOutputStream(Files.newOutputStream(cache.resolve("made-up.gz")))) {
            file.write((header + "\n900001|||A|P|O|5|2026-12-21").getBytes(UTF_8));
        }
        NavProperties nav = new NavProperties(URI.create("http://127.0.0.1:1/latest"),
                URI.create("http://127.0.0.1:1/history"), true, false, null, cache, 1000, 1, null, 7, 31, false,
                Duration.ofMinutes(2), new BigDecimal("25"), 30);

        NavSource source = new NavConfiguration().navSource(nav, Clock.systemUTC(), profiles);

        assertThat(source.read(NavLayout.LATEST, "made-up.gz").rows()).hasSize(1);
    }
}
