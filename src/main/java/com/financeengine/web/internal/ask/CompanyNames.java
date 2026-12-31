package com.financeengine.web.internal.ask;

import com.financeengine.filings.api.Company;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** Which followed company a question names. It does not guess. */
@Component
class CompanyNames {

    /**
     * @param sure whether the question clearly names each of them: by the whole name or its first
     *        words, with no other word that could be part of a name; otherwise they only share a word
     */
    record Match(List<Company> companies, boolean sure) {
    }

    // One first word of a longer name, such as that of a business group, could be another company.
    private static final int LEADING_WORDS = 2;

    private final Words words;

    CompanyNames(Words words) {
        this.words = words;
    }

    Match match(List<String> question, List<Company> followed) {
        List<Company> leading = new ArrayList<>();
        List<Company> whole = new ArrayList<>();
        List<Company> shared = new ArrayList<>();
        int longest = 0;
        for (Company company : followed) {
            List<String> name = name(company);
            int said = said(question, name);
            boolean enough = said > 0 && (said == name.size() || said >= LEADING_WORDS);
            if (enough && restIsNotAName(question, name.subList(0, said))) {
                if (said < name.size()) {
                    leading.add(company);
                } else if (said >= longest) {
                    if (said > longest) {
                        whole.clear();
                        longest = said;
                    }
                    whole.add(company);
                }
            } else if (question.stream().anyMatch(word -> name.contains(word) && !words.ignorable(word))) {
                shared.add(company);
            }
        }
        if (!whole.isEmpty()) {
            return new Match(whole, true);
        }
        return leading.isEmpty() ? new Match(shared, false) : new Match(leading, true);
    }

    /** How many of the name's first words the question holds, in order and side by side. */
    private static int said(List<String> question, List<String> name) {
        int said = name.size();
        while (said > 0 && !Words.holds(question, name.subList(0, said))) {
            said--;
        }
        return said;
    }

    private boolean restIsNotAName(List<String> question, List<String> said) {
        int start = Collections.indexOfSubList(question, said);
        return Stream.concat(question.subList(0, start).stream(),
                        question.subList(start + said.size(), question.size()).stream())
                .allMatch(words::ignorable);
    }

    /** The words of the name, without its legal ending. */
    static List<String> name(Company company) {
        return Words.of(company.name()).stream()
                .filter(word -> !word.equals("limited") && !word.equals("ltd"))
                .toList();
    }
}
