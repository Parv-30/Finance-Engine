package com.financeengine.interests.internal.topics;

import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.Topic;
import com.financeengine.interests.api.TopicTag;
import com.financeengine.marketdata.api.ListedFund;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Links open-ended funds to topics by their name and category line, and by nothing else. */
class FundTopics {

    private static final Pattern OPEN_ENDED =
            Pattern.compile("open ended schemes\\s*\\(\\s*(.*?)\\s*\\)", Pattern.CASE_INSENSITIVE);

    record Linked(ListedFund fund, List<TopicTag> tags) {
    }

    private final TopicCatalogue catalogue;

    FundTopics(TopicCatalogue catalogue) {
        this.catalogue = catalogue;
    }

    /** Only the funds that have a topic. */
    List<Linked> of(List<ListedFund> funds) {
        return funds.stream()
                .flatMap(fund -> categoryLine(fund).map(line -> new Linked(fund, tags(fund.name(), line))).stream())
                .filter(linked -> !linked.tags().isEmpty())
                .toList();
    }

    /** Empty unless the fund is open ended. */
    private static Optional<String> categoryLine(ListedFund fund) {
        if (fund.category() == null) {
            return Optional.empty();
        }
        Matcher heading = OPEN_ENDED.matcher(fund.category().strip());
        return heading.matches() ? Optional.of(heading.group(1)) : Optional.empty();
    }

    private List<TopicTag> tags(String name, String line) {
        Map<String, LinkBasis> bases = new HashMap<>();
        catalogue.namedByFund(name)
                .forEach((topic, words) -> bases.put(topic, new LinkBasis(LinkSource.FUND_NAME, words)));
        catalogue.topicsOfCategory(line)
                .forEach(topic -> bases.putIfAbsent(topic, new LinkBasis(LinkSource.FUND_CATEGORY, line)));
        return catalogue.topics().stream()
                .map(Topic::slug)
                .filter(bases::containsKey)
                .map(topic -> new TopicTag(topic, bases.get(topic)))
                .toList();
    }
}
