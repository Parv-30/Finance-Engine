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
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The model behind its checks: switched on, within size and rate limits, and not asked twice. */
class GuardedLanguageModel implements LanguageModel {

    private static final Logger LOG = LoggerFactory.getLogger(GuardedLanguageModel.class);

    private final AiProperties properties;
    private final CallStore calls;
    private final ChatClient client;
    private final Clock clock;
    private final Limits limits;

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
        Optional<String> earlier = calls.reply(hash);
        if (earlier.isPresent()) {
            return new ModelReply(earlier.get(), properties.model(), true);
        }
        UUID id = admit(request, hash);
        ChatClient.Answer answer = send(request);
        calls.finish(id, new CallStore.CallResult(answer.outcome(), answer.httpStatus(), answer.inputTokens(),
                answer.outputTokens(), answer.reply()));
        if (answer.outcome() == CallStore.Outcome.OK) {
            return new ModelReply(answer.reply(), properties.model(), false);
        }
        throw failure(request, answer);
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
            throw new ModelUnavailableException("The model is not asked now: a call limit or a pause", wait.get());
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
