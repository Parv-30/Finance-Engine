package com.financeengine.interests.internal.suggest;

import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.PathKind;
import com.financeengine.interests.api.PathStep;
import com.financeengine.interests.api.Signal;
import com.financeengine.interests.api.Topic;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The fixed templates of a suggestion's reason and path. */
final class Reasons {

    private final Map<String, String> names;

    Reasons(TopicCatalogue catalogue) {
        names = catalogue.topics().stream().collect(Collectors.toMap(Topic::slug, Topic::name));
    }

    String reason(Match match, Map<Signal, Integer> counts) {
        TopicPath path = match.best();
        StringBuilder reason = new StringBuilder("Matches your interest in ").append(names.get(path.viaTopic()));
        if (!counts.isEmpty()) {
            reason.append(counts.entrySet().stream()
                    .map(count -> counted(count.getKey(), count.getValue()))
                    .collect(Collectors.joining(", ", " (from ", ")")));
        }
        reason.append(". ");
        if (!path.viaTopic().equals(path.itemTopic())) {
            reason.append(names.get(path.itemTopic())).append(" is related to it. ");
        }
        return reason.append(link(match.item().item().type(), path.basis())).toString();
    }

    List<PathStep> path(Match match) {
        TopicPath path = match.best();
        List<PathStep> steps = new ArrayList<>();
        steps.add(new PathStep(PathKind.INTEREST, names.get(path.viaTopic())));
        if (!path.viaTopic().equals(path.itemTopic())) {
            steps.add(new PathStep(PathKind.RELATED, names.get(path.itemTopic())));
        }
        steps.add(new PathStep(PathKind.ITEM, match.item().name()));
        return steps;
    }

    private static String counted(Signal signal, int count) {
        String plural = count == 1 ? "" : "s";
        return switch (signal) {
            case HINT -> "your hint";
            case OPEN -> count + " open" + plural;
            case SAVE -> count + " save" + plural;
            case SHORTLIST -> count + " shortlist" + plural;
            case DISMISS -> count + " \"not for me\"";
        };
    }

    private static String link(ItemType type, LinkBasis basis) {
        String item = type == ItemType.COMPANY ? "This company" : "This fund";
        return switch (basis.source()) {
            case SEED_FILE -> item + " is tagged: " + sentence(basis.detail());
            case OWNER -> item + " is tagged by you.";
            case FUND_NAME -> item + " is linked because its name mentions \"" + basis.detail() + "\".";
            case FUND_CATEGORY -> item + " is linked because its category is " + sentence(basis.detail());
        };
    }

    private static String sentence(String text) {
        return text.endsWith(".") ? text : text + ".";
    }
}
