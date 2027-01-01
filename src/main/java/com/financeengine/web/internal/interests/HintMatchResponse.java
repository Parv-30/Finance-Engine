package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.HintMatch;
import com.financeengine.interests.api.MatchedBy;
import java.util.List;

record HintMatchResponse(List<String> topics, MatchedBy matchedBy) {

    static HintMatchResponse of(HintMatch match) {
        return new HintMatchResponse(match.topics(), match.matchedBy());
    }
}
