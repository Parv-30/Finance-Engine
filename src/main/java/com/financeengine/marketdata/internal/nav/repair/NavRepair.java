package com.financeengine.marketdata.internal.nav.repair;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelRejectedException;
import com.financeengine.ai.api.ModelUnavailableException;
import com.financeengine.engine.api.FailedStep;
import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.ProposedBy;
import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.RepairOutcome;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepRepair;
import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.profile.NavDateFormat;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfile;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfiles;
import com.financeengine.marketdata.internal.nav.store.NavChecks;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Examines a dead step of the NAV collection, and applies what the owner approves. A reason is our
 * own words and counts only: never an exception's message or anything of the file.
 */
class NavRepair implements StepRepair {

    private static final String WORKFLOW = "marketdata.nav-collection";
    private static final Duration RETRY_AFTER = Duration.ofHours(1);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final NavSource source;
    private final ReadingProfiles profiles;
    private final ModelColumns model;
    private final RepairMemory memory;
    private final Supplier<List<Repair>> recentRepairs;
    private final Clock clock;
    private final ZoneId zone;
    private final Verification verification;

    NavRepair(NavSource source, ReadingProfiles profiles, StoredNavs stored, RepairMemory memory,
            LanguageModel model,
            Supplier<List<Repair>> recentRepairs, Clock clock, ZoneId zone, NavChecks limits) {
        this.source = source;
        this.profiles = profiles;
        this.model = new ModelColumns(model, memory);
        this.memory = memory;
        this.recentRepairs = recentRepairs;
        this.clock = clock;
        this.zone = zone;
        this.verification = new Verification(stored, limits);
    }

    @Override
    public String workflow() {
        return WORKFLOW;
    }

    @Override
    public RepairOutcome examine(FailedStep step) {
        return switch (step.step()) {
            case "fetch-latest", "fetch-history" -> download(step);
            case "load-latest" -> load(NavLayout.LATEST, step);
            case "load-history" -> load(NavLayout.HISTORY, step);
            default -> notRepairable("nav-step:" + step.step(), "This step cannot be repaired");
        };
    }

    @Override
    public Runnable apply(UUID repairId, String patchJson) {
        ReadingProfile profile = JSON.readValue(patchJson, ReadingProfile.class);
        return () -> profiles.add(profile, repairId);
    }

    private static RepairOutcome download(FailedStep step) {
        return PermanentStepException.class.getName().equals(step.exceptionType())
                ? notRepairable("nav-step:" + step.step(), "The download failed in a way that will not pass")
                : new RepairOutcome.RetryLater(RETRY_AFTER);
    }

    private RepairOutcome load(NavLayout layout, FailedStep step) {
        JsonNode input = JSON.readTree(step.inputJson());
        String unreadable = "nav-file:" + layout;
        if (input.get("path") == null) {
            return notRepairable(unreadable, "There is no saved file to examine");
        }
        String path = input.get("path").asString();
        Optional<TableFile> table;
        try (Reader text = source.text(path)) {
            table = TableFile.read(text);
        } catch (PermanentStepException e) {
            return notRepairable(unreadable, "The saved file is missing");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (table.isEmpty()) {
            return notRepairable(unreadable, "The file does not look like a table of prices");
        }
        return diagnose(new Fault(layout, table.get(), path, date(input, "coversFrom"),
                date(input, "coversThrough")));
    }

    /** A changed file, with the dates a history file was asked for. */
    private record Fault(NavLayout layout, TableFile file, String path, LocalDate from, LocalDate through) {

        String signature() {
            return "nav-layout:" + layout + ":" + sha256(file.header());
        }
    }

    private RepairOutcome diagnose(Fault fault) {
        if (profiles.find(fault.layout(), fault.file().header()).isPresent()) {
            return notRepairable(fault.signature(), "This header already has a reading profile");
        }
        if (wasTurnedDown(fault)) {
            return notRepairable(fault.signature(), "You turned down a fix for this header");
        }
        Optional<Map<Field, Integer>> byRules = byRules(fault.file());
        if (byRules.isPresent()) {
            return propose(fault, byRules.get(), ProposedBy.RULES);
        }
        if (hasRepair(fault, RepairStatus.PROPOSED)) {
            return notRepairable(fault.signature(), "A fix for this header is already waiting for you");
        }
        try {
            Optional<Map<Field, Integer>> byModel = model.ask(fault.layout(), fault.file());
            return byModel.isPresent()
                    ? propose(fault, byModel.get(), ProposedBy.MODEL)
                    : notRepairable(fault.signature(), 
                            "The model gave no usable answer for this header and is not asked again");
        } catch (ModelNotConfiguredException e) {
            return notRepairable(fault.signature(), "The columns are not known by name and AI is not set up");
        } catch (ModelRejectedException e) {
            return notRepairable(fault.signature(), "The model refused the request");
        } catch (ModelUnavailableException e) {
            if (e.retryAfter().isPositive()) {
                throw new StepDeferredException("Waiting for the model", e.retryAfter());
            }
            throw e;
        }
    }

    // Only if every field is headed by the publisher's name for it, once.
    private static Optional<Map<Field, Integer>> byRules(TableFile file) {
        List<String> headings = file.columns();
        Map<Field, Integer> columns = new EnumMap<>(Field.class);
        for (Field field : Field.values()) {
            int[] found = IntStream.range(0, headings.size())
                    .filter(index -> field.isHeadedBy(headings.get(index)))
                    .toArray();
            if (found.length != 1) {
                return Optional.empty();
            }
            columns.put(field, found[0] + 1);
        }
        return Optional.of(columns);
    }

    // Remembered, as a rejected repair does not stay among the recent ones.
    private boolean wasTurnedDown(Fault fault) {
        RepairMemory.Header known =
                memory.find(fault.layout(), fault.file().header()).orElse(RepairMemory.Header.NEW);
        if (known.rejected()) {
            return true;
        }
        if (!hasRepair(fault, RepairStatus.REJECTED)) {
            return false;
        }
        memory.save(fault.layout(), fault.file().header(),
                new RepairMemory.Header(known.calls(), known.fault(), known.columns(), true));
        return true;
    }

    // Whether a recent repair of this layout and header has the status.
    private boolean hasRepair(Fault fault, RepairStatus status) {
        return recentRepairs.get().stream()
                .filter(repair -> repair.status() == status && WORKFLOW.equals(repair.workflow()))
                .filter(repair -> repair.evidenceJson() != null)
                .map(repair -> JSON.readTree(repair.evidenceJson()))
                .anyMatch(evidence -> fault.layout().name().equals(evidence.path("layout").asString(""))
                        && fault.file().header().equals(evidence.path("newHeader").asString("")));
    }

    private RepairOutcome propose(Fault fault, Map<Field, Integer> columns, ProposedBy by) {
        Optional<NavDateFormat> format = fault.file().dateFormat(columns.get(Field.DATE));
        if (format.isEmpty()) {
            return notRepairable(fault.signature(), "The dates are in no known day-first format");
        }
        ReadingProfile profile;
        try {
            profile = new ReadingProfile(fault.layout(), fault.file().header(), fault.file().separator(),
                    format.get(), Field.columns(columns));
        } catch (IllegalArgumentException e) {
            // Under the built-in header only the date format may differ.
            return notRepairable(fault.signature(), "The layout of the file has not changed");
        }
        Verification.Result result = verification.verify(read(profile, fault.path()),
                LocalDate.ofInstant(clock.instant(), zone), fault.from(), fault.through(),
                otherNumbers(fault.file(), columns, format.get()));
        if (!result.comparable()) {
            return notRepairable(fault.signature(), "There are no stored prices to compare the file with");
        }
        String failed = result.checks().stream()
                .filter(check -> !check.ok())
                .map(check -> check.name() + " (" + check.passed() + " of " + check.of() + ")")
                .collect(Collectors.joining(", "));
        if (!failed.isEmpty()) {
            return notRepairable(fault.signature(), "Failed checks: " + failed);
        }
        return new RepairOutcome.Proposed(fault.signature(), JSON.writeValueAsString(profile), by,
                JSON.writeValueAsString(evidence(fault, profile, columns, result)));
    }

    // The numbers of every column that was taken neither for the price nor for the fund's code.
    private static List<Map<StoredNavs.Key, BigDecimal>> otherNumbers(TableFile file,
            Map<Field, Integer> columns, NavDateFormat format) {
        int code = columns.get(Field.SCHEME_CODE);
        return IntStream.rangeClosed(1, file.columns().size())
                .filter(column -> column != code && column != columns.get(Field.NAV))
                .mapToObj(column -> file.numbers(column, code, columns.get(Field.DATE), format))
                .flatMap(Optional::stream)
                .toList();
    }

    private ParsedNavFile read(ReadingProfile profile, String path) {
        try (Reader text = source.text(path)) {
            return NavParser.parse(profile.layout(), profile.convert(text));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private record Column(String field, int column, String heading) {
    }

    /** Shown to the owner. Written as JSON by the serializer, as headings and names are untrusted. */
    private record Evidence(NavLayout layout, String oldHeader, String newHeader, String separator,
            NavDateFormat dateFormat, List<Column> columns, List<Verification.Check> checks,
            List<Verification.Sample> samples) {
    }

    private static Evidence evidence(Fault fault, ReadingProfile profile, Map<Field, Integer> columns,
            Verification.Result result) {
        List<String> headings = fault.file().columns();
        List<Column> taken = Arrays.stream(Field.values())
                .map(field -> new Column(field.key(), columns.get(field), headings.get(columns.get(field) - 1)))
                .toList();
        return new Evidence(fault.layout(), BuiltInHeaders.of(fault.layout()), fault.file().header(),
                String.valueOf(profile.separator().mark()), profile.dateFormat(), taken, result.checks(),
                result.samples());
    }

    private static LocalDate date(JsonNode input, String name) {
        JsonNode value = input.get(name);
        return value == null || value.isNull() ? null : LocalDate.parse(value.asString());
    }

    private static RepairOutcome notRepairable(String signature, String reason) {
        return new RepairOutcome.NotRepairable(signature, reason);
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }
}
