package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.ActivityKind;
import com.financeengine.interests.api.CompanyTopics;
import com.financeengine.interests.api.GraphState;
import com.financeengine.interests.api.GraphStatus;
import com.financeengine.interests.api.HintMatch;
import com.financeengine.interests.api.InterestItem;
import com.financeengine.interests.api.InterestProfile;
import com.financeengine.interests.api.Interests;
import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.ItemNotFoundException;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.LearnedTopic;
import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.MatchedBy;
import com.financeengine.interests.api.PathKind;
import com.financeengine.interests.api.PathStep;
import com.financeengine.interests.api.Signal;
import com.financeengine.interests.api.Suggestion;
import com.financeengine.interests.api.SuggestionList;
import com.financeengine.interests.api.SuggestionMethod;
import com.financeengine.interests.api.Suggestions;
import com.financeengine.interests.api.Topic;
import com.financeengine.interests.api.TopicTag;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Made-up answers, and a note of what was asked. */
class StandInInterests implements Interests, Suggestions, CompanyTopics {

    static final UUID COMPANY = UUID.fromString("00000000-0000-0000-0000-000000000001");

    final List<Object> received = new ArrayList<>();
    RuntimeException failure;
    Optional<Instant> lastSynced = Optional.empty();

    @Override
    public InterestProfile profile() {
        asked("profile");
        return new InterestProfile(List.of(new Topic("banking", "Banking")),
                List.of(new LearnedTopic("banking", new BigDecimal("6.000"), new BigDecimal("1E+0"),
                        Map.of(Signal.OPEN, 3, Signal.HINT, 1))),
                List.of(new InterestItem(new ItemRef(ItemType.FUND, "101"), "Made-up Fund")),
                List.of(new InterestItem(new ItemRef(ItemType.COMPANY, COMPANY.toString()), "Alpha")),
                new GraphStatus(lastSynced.isPresent() ? GraphState.IN_SYNC : GraphState.OFF, lastSynced));
    }

    @Override
    public HintMatch match(String text, boolean useModel) {
        asked(text, useModel);
        return new HintMatch(List.of("banking"), MatchedBy.WORDS);
    }

    @Override
    public void setHint(List<String> topics) {
        asked(topics);
    }

    @Override
    public void record(ActivityKind kind, ItemRef item) {
        asked(kind, item);
    }

    @Override
    public void reset() {
        asked("reset");
    }

    @Override
    public SuggestionList top(ItemType type, int limit) {
        asked(type, limit);
        if (limit < 1 || limit > 20) {
            throw new InvalidInterestException("The limit is from 1 to 20");
        }
        return new SuggestionList(SuggestionMethod.SIMPLE, 2, false, List.of(new Suggestion(
                new ItemRef(ItemType.COMPANY, COMPANY.toString()), "Alpha", new BigDecimal("0.750"),
                "Matches your interest in Banking.",
                List.of(new PathStep(PathKind.INTEREST, "Banking"), new PathStep(PathKind.ITEM, "Alpha")))));
    }

    @Override
    public List<TopicTag> tags(UUID companyId) {
        asked(companyId);
        return List.of(new TopicTag("banking", new LinkBasis(LinkSource.OWNER, "")));
    }

    @Override
    public void replace(UUID companyId, List<String> topics) {
        asked(companyId, topics);
    }

    void missing() {
        failure = new ItemNotFoundException("There is no such company");
    }

    private void asked(Object... what) {
        if (failure != null) {
            throw failure;
        }
        received.addAll(List.of(what));
    }
}
