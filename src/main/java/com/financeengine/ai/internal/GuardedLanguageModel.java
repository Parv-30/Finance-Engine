package com.financeengine.ai.internal;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelRejectedException;
import com.financeengine.ai.api.ModelReply;
import com.financeengine.ai.api.ModelRequest;
import com.financeengine.ai.api.ModelState;
import com.financeengine.ai.api.ModelUnavailableException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The model behind its checks: switched on, within size and rate limits, and not asked twice. */
class GuardedLanguageModel implements LanguageModel {

    private static final Logger LOG = LoggerFactory.getLogger(GuardedLanguageModel.class);
    private static final Duration SAME_REQUEST_WAIT = Duration.ofSeconds(10);

    private final AiProperties properties;
    private final CallStore calls;
    private final ChatClient client;
    private final Clock clock;
    private final Limits limits;
    // In memory only: a restart ends the calls that were on their way.
    private final Set<String> onTheWay = ConcurrentHashMap.newKeySet();

    GuardedLanguageModel(AiProperties properties, CallStore calls, ChatClient client, Clock clock) {
        this.properties = properties;
        this.calls = calls;
        this.client = client;
        this.clock = clock;
        this.limits = new Limits(properties.requestsPerMinute(), properties.maxCallsPerDay());
    }

    @Override
    public ModelReply ask(ModelRequest request) {
        requireUsable(request);
        String hash = hash(request);
        Optional<ModelReply> earlier = earlier(hash);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        if (!onTheWay.add(hash)) {
            throw new ModelUnavailableException("The same request is already being asked", SAME_REQUEST_WAIT);
        }
        try {
            // Looked up again: the same request may have ended since the first look.
            return earlier(hash).orElseGet(() -> askService(request, hash));
        } finally {
            onTheWay.remove(hash);
        }
    }

    @Override
    public void discard(ModelRequest request) {
        calls.discard(hash(request), clock.instant());
    }

    private Optional<ModelReply> earlier(String hash) {
        return calls.reply(hash).map(text -> new ModelReply(text, properties.model(), true));
    }

    private ModelReply askService(ModelRequest request, String hash) {
        UUID id = admit(request, hash);
        ChatClient.Answer answer = send(request);
        calls.finish(id, result(request, answer));
        if (answer.outcome() == CallStore.Outcome.OK) {
            return new ModelReply(answer.reply(), properties.model(), false);
        }
        throw failure(request, answer);
    }

    private CallStore.CallResult result(ModelRequest request, ChatClient.Answer answer) {
        Instant now = clock.instant();
        Instant retryAt = answer.outcome() == CallStore.Outcome.RATE_LIMITED ? now.plus(answer.retryAfter()) : null;
        // Only a successful call has a reply, and the table requires it to have one, if empty.
        boolean dropped = !request.keepReply() && answer.outcome() == CallStore.Outcome.OK;
        return new CallStore.CallResult(answer.outcome(), answer.httpStatus(), answer.inputTokens(),
                answer.outputTokens(), dropped ? "" : answer.reply(), now, retryAt, dropped ? now : null);
    }

    @Override
    public ModelState state() {
        Instant now = clock.instant();
        CallStore.Usage usage = calls.usage(now);
        return new ModelState(properties.configured(), properties.model(), usage.callsToday(),
                properties.maxCallsPerDay(), limits.pausedUntil(usage, now).orElse(null));
    }

    private void requireUsable(ModelRequest request) {
        if (!properties.configured()) {
            throw new ModelNotConfiguredException("The model is not set up: finance.ai.enabled must be true, "
                    + "with finance.ai.model and NVIDIA_API_KEY set");
        }
        long characters = (long) request.instructions().length() + request.untrustedText().length();
        if (characters > properties.maxInputChars()) {
            throw new ModelRejectedException("The text is " + characters + " characters; the limit is "
                    + properties.maxInputChars());
        }
        if (request.maxOutputTokens() > properties.maxOutputTokens()) {
            throw new ModelRejectedException("The reply may be at most " + properties.maxOutputTokens()
                    + " output tokens");
        }
    }

    private UUID admit(ModelRequest request, String hash) {
        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        CallStore.NewCall call = new CallStore.NewCall(id, hash, request.purpose(), properties.model(),
                request.promptVersion(), now);
        Optional<Duration> wait = calls.admit(call, usage -> limits.refusal(usage, now));
        if (wait.isPresent()) {
            throw new ModelUnavailableException("The model is not asked now: a call limit, a pause or a wait", wait.get());
        }
        return id;
    }

    // An interrupted call stays pending: it may have been received, so it still counts.
    private ChatClient.Answer send(ModelRequest request) {
        try {
            return client.complete(request);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelUnavailableException("The call to the model was interrupted", Duration.ZERO);
        }
    }

    private RuntimeException failure(ModelRequest request, ChatClient.Answer answer) {
        String message = "The model call failed: " + answer.problem()
                + (answer.httpStatus() == null ? "" : " (HTTP " + answer.httpStatus() + ")");
        LOG.warn("{} purpose={}", message, request.purpose());
        return answer.outcome() == CallStore.Outcome.REJECTED
                ? new ModelRejectedException(message)
                : new ModelUnavailableException(message, answer.retryAfter());
    }

    private String hash(ModelRequest request) {
        MessageDigest digest = sha256();
        for (String part : new String[] {properties.model(), request.purpose(), request.promptVersion(),
                request.instructions(), request.untrustedText(), Integer.toString(request.maxOutputTokens())}) {
            byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
            // With its length, so that text cannot move from one part to the next unnoticed.
            digest.update((bytes.length + ":").getBytes(StandardCharsets.US_ASCII));
            digest.update(bytes);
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
