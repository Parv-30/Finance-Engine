package com.financeengine.web.internal.ask;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Item;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** Works out what is asked from a list of words, and has the matching answer put together. */
@Component
class AskService {

    private static final int CHOICES = 10;

    private final Words words;
    private final CompanyNames names;
    private final Companies companies;
    private final CompanyAnswers company;
    private final FundAnswers funds;
    private final OwnerAnswers owner;

    AskService(Words words, CompanyNames names, Companies companies, CompanyAnswers company, FundAnswers funds,
            OwnerAnswers owner) {
        this.words = words;
        this.names = names;
        this.companies = companies;
        this.company = company;
        this.funds = funds;
        this.owner = owner;
    }

    Answer answer(String question) {
        List<String> asked = Words.of(question);
        Reply reply = new Reply();
        Optional<Words.Term> term = words.term(asked);
        if (term.isPresent()) {
            reply.text(term.get().text(), reply.source(Answer.Kind.GLOSSARY,
                    "Our glossary: " + term.get().title(), null, null));
            return reply.as(Answer.Topic.GLOSSARY);
        }
        if (words.has(asked, "data")) {
            owner.dataStatus(reply);
            return reply.as(Answer.Topic.DATA_STATUS);
        }
        if (aboutOwnMoney(asked)) {
            ownMoney(asked, reply);
            return reply.as(Answer.Topic.MY_INVESTMENTS);
        }
        if (words.has(asked, "top") && words.has(asked, "fund.words")) {
            funds.top(asked, reply);
            return reply.as(Answer.Topic.TOP_FUNDS);
        }
        if (words.has(asked, "fund.words")) {
            if (!funds.fund(asked, reply)) {
                reply.missing("No fund matches. Try part of its name as the Funds page shows it", "#/funds");
            }
            return reply.as(Answer.Topic.FUND);
        }
        return aboutACompany(asked, reply);
    }

    /** The totals are of everything since the first entry; nothing narrower is passed off as them. */
    private void ownMoney(List<String> asked, Reply reply) {
        Set<String> period = words.vocabulary("period");
        List<String> said = asked.stream()
                .filter(word -> period.contains(word) || word.matches("\\d{1,4}"))
                .toList();
        Set<String> whole = words.vocabulary("filler", "mine", "mine.money", "mine.change", "mine.whole", "period");
        if (!asked.stream().allMatch(word -> whole.contains(word) || said.contains(word))) {
            owner.onlyAllTogether(reply);
        } else if (said.isEmpty() || currentValue(asked, said)) {
            owner.investments(reply);
        } else {
            owner.noPeriods(reply);
        }
    }

    /** What it is worth today is the current value; a gain or a purchase today is not. */
    private boolean currentValue(List<String> asked, List<String> said) {
        return said.stream().allMatch("today"::equals) && words.has(asked, "mine.value")
                && !words.has(asked, "mine.change");
    }

    private boolean aboutOwnMoney(List<String> asked) {
        boolean mine = asked.contains("my") || asked.contains("i");
        return mine && (words.has(asked, "mine.money") || words.has(asked, "mine.change"))
                || words.has(asked, "mine");
    }

    private Answer aboutACompany(List<String> asked, Reply reply) {
        List<Company> followed = companies.all();
        CompanyNames.Match match = names.match(asked, followed);
        if (match.sure() && match.companies().size() == 1) {
            Company one = match.companies().getFirst();
            // The name's own words are not a topic: a company may be called after one.
            List<String> rest = asked.stream().filter(word -> !CompanyNames.name(one).contains(word)).toList();
            return about(one, rest, reply);
        }
        Answer.Topic topic = topic(asked);
        if (!match.companies().isEmpty()) {
            offer(match.companies(), asked, reply);
            return reply.as(topic == Answer.Topic.UNKNOWN ? Answer.Topic.COMPANY_OVERVIEW : topic);
        }
        boolean noName = asked.stream().allMatch(words::ignorable);
        if (noName && topic != Answer.Topic.UNKNOWN) {
            if (followed.isEmpty()) {
                reply.missing("You do not follow any company yet", "#/companies");
            }
            offer(followed, asked, reply);
            return reply.as(topic);
        }
        // A fund asked for by its name alone, such as "price of" one.
        if (!noName && funds.fund(asked, reply)) {
            return reply.as(Answer.Topic.FUND);
        }
        if (topic != Answer.Topic.UNKNOWN) {
            reply.missing("No company you follow has that name. You can add it", "#/companies");
            return reply.as(topic);
        }
        words.examples().forEach(example -> reply.choice(example, example));
        return reply.as(Answer.Topic.UNKNOWN);
    }

    private Answer about(Company one, List<String> rest, Reply reply) {
        Answer.Topic topic = topic(rest);
        switch (topic) {
            case COMPANY_RISKS -> company.risks(one, reply);
            case COMPANY_FIGURE -> words.found(rest, "unavailable").ifPresentOrElse(
                    figure -> company.unavailable(one, figure, reply),
                    () -> company.figures(one, items(rest), reply));
            case SHARE_PRICE -> company.price(one, reply);
            default -> {
                company.overview(one, reply);
                return reply.as(Answer.Topic.COMPANY_OVERVIEW);
            }
        }
        return reply.as(topic);
    }

    private Answer.Topic topic(List<String> asked) {
        if (words.has(asked, "risk")) {
            return Answer.Topic.COMPANY_RISKS;
        }
        if (words.has(asked, "unavailable") || !items(asked).isEmpty()) {
            return Answer.Topic.COMPANY_FIGURE;
        }
        if (words.has(asked, "price")) {
            return Answer.Topic.SHARE_PRICE;
        }
        return words.has(asked, "overview") ? Answer.Topic.COMPANY_OVERVIEW : Answer.Topic.UNKNOWN;
    }

    private List<Item> items(List<String> asked) {
        List<Item> items = new ArrayList<>();
        if (words.has(asked, "figure.sales")) {
            items.add(Item.REVENUE);
        }
        if (words.has(asked, "figure.profit")) {
            items.add(Item.PROFIT_AFTER_TAX);
        }
        if (words.has(asked, "figure.debt")) {
            items.add(Item.BORROWINGS_LONG);
            items.add(Item.BORROWINGS_SHORT);
        }
        if (words.has(asked, "figure.assets")) {
            items.add(Item.TOTAL_ASSETS);
        }
        if (words.has(asked, "figure.cashflow")) {
            items.add(Item.OPERATING_CASH_FLOW);
        } else if (words.has(asked, "figure.cash")) {
            items.add(Item.CASH);
        }
        return items;
    }

    private void offer(List<Company> offered, List<String> asked, Reply reply) {
        String about = switch (topic(asked)) {
            case COMPANY_RISKS -> "risks of ";
            case SHARE_PRICE -> "share price of ";
            case COMPANY_FIGURE -> words.found(asked, "unavailable").orElseGet(() -> Stream.of("figure.sales", "figure.profit", "figure.debt", "figure.assets",
                            "figure.cashflow", "figure.cash")
                    .flatMap(name -> words.found(asked, name).stream())
                    .collect(Collectors.joining(" "))) + " of ";
            default -> "overview of ";
        };
        offered.stream().limit(CHOICES)
                .forEach(one -> reply.choice(one.name(), about + one.name()));
    }
}
