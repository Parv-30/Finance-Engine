package com.financeengine.repairscore;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelReply;
import com.financeengine.ai.api.ModelRequest;
import com.financeengine.ai.api.ModelState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** The model the application under score is given: none, a scripted one or the real one. */
final class ScoreModel implements LanguageModel {

    private volatile LanguageModel delegate;

    void use(LanguageModel model) {
        delegate = model;
    }

    /** As with AI switched off. */
    void off() {
        delegate = null;
    }

    @Override
    public ModelReply ask(ModelRequest request) {
        return present().ask(request);
    }

    @Override
    public void discard(ModelRequest request) {
        present().discard(request);
    }

    @Override
    public ModelState state() {
        return present().state();
    }

    private LanguageModel present() {
        LanguageModel model = delegate;
        if (model == null) {
            throw new ModelNotConfiguredException("AI is off for this score");
        }
        return model;
    }

    /** Answers from the header line it is sent, willingly, also where the file is wrong. */
    static final class Scripted implements LanguageModel {

        private final List<ModelRequest> asked = new ArrayList<>();

        @Override
        public synchronized ModelReply ask(ModelRequest request) {
            asked.add(request);
            String header = request.untrustedText().lines().findFirst().orElseThrow();
            char mark = ";,|\t".chars().mapToObj(c -> (char) c)
                    .max((one, other) -> Long.compare(count(header, one), count(header, other)))
                    .map(Character::charValue)
                    .orElseThrow();
            String[] headings = header.split("\\Q" + mark + "\\E", -1);
            StringBuilder reply = new StringBuilder("The columns are:\n");
            for (int i = 0; i < headings.length; i++) {
                String key = Faults.keyOf(headings[i]);
                if (key != null) {
                    reply.append(field(key)).append('=').append(i + 1).append('\n');
                }
            }
            return new ModelReply(reply.toString(), "scripted", false);
        }

        synchronized int calls() {
            return asked.size();
        }

        private static long count(String text, char mark) {
            return text.chars().filter(c -> c == mark).count();
        }

        private static String field(String key) {
            return switch (key) {
                case "code" -> "scheme_code";
                case "isinG" -> "isin_growth";
                case "isinR" -> "isin_reinvestment";
                default -> key;
            };
        }

        @Override
        public void discard(ModelRequest request) {
        }

        @Override
        public ModelState state() {
            return new ModelState(true, "scripted", calls(), Integer.MAX_VALUE, null);
        }
    }

    /**
     * The real model, spaced to its per-minute limit, capped, and asked once for each request: the
     * database is emptied between cases, and the modes would otherwise pay for the same question.
     */
    static final class Real implements LanguageModel {

        static final int MAX_CALLS = 30;
        private static final long GAP_MILLIS = 7_000;

        private final LanguageModel model;
        private final long gapMillis;
        private final Map<String, ModelReply> replies = new HashMap<>();
        private int calls;
        private int unanswered;
        private boolean capHit;
        private long nextAt;

        Real(LanguageModel model) {
            this(model, GAP_MILLIS);
        }

        Real(LanguageModel model, long gapMillis) {
            this.model = model;
            this.gapMillis = gapMillis;
        }

        @Override
        public synchronized ModelReply ask(ModelRequest request) {
            ModelReply known = replies.get(key(request));
            if (known != null) {
                return known;
            }
            if (calls >= MAX_CALLS) {
                capHit = true;
                unanswered++;
                throw new ModelNotConfiguredException("The score has used its " + MAX_CALLS + " calls");
            }
            space();
            calls++;
            ModelReply reply;
            try {
                reply = model.ask(request);
            } catch (RuntimeException e) {
                unanswered++;
                throw e;
            }
            replies.put(key(request), reply);
            return reply;
        }

        private void space() {
            try {
                Thread.sleep(Math.max(0, nextAt - System.currentTimeMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Stopped while waiting to ask the model", e);
            }
            nextAt = System.currentTimeMillis() + gapMillis;
        }

        synchronized int calls() {
            return calls;
        }

        /** How often a question got no answer: the model failed, or the cap refused it. */
        synchronized int unanswered() {
            return unanswered;
        }

        synchronized boolean capHit() {
            return capHit;
        }

        @Override
        public synchronized void discard(ModelRequest request) {
            replies.remove(key(request));
            model.discard(request);
        }

        @Override
        public ModelState state() {
            return model.state();
        }

        private static String key(ModelRequest request) {
            return request.instructions() + '\0' + request.untrustedText();
        }
    }
}
