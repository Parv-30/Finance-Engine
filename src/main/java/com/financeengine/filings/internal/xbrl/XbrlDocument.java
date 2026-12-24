package com.financeengine.filings.internal.xbrl;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * The facts of an XBRL instance with their contexts and units. Contexts with a dimension are
 * left out, so their facts belong to no period.
 */
final class XbrlDocument {

    private static final String INSTANCE = "http://www.xbrl.org/2003/instance";
    private static final String CURRENCIES = "http://www.xbrl.org/2003/iso4217";
    // in-capmkt is SEBI's; in-bse-fin is what the exchanges used before it.
    private static final Pattern TAXONOMY = Pattern.compile("http://www\\.sebi\\.gov\\.in/xbrl/[0-9-]+/in-capmkt"
            + "|http://www\\.bseindia\\.com/xbrl/fin/[0-9-]+/in-bse-fin");
    // Older bank files give these with no unitRef; no other fact is allowed to.
    private static final Map<String, String> UNSTATED_UNITS =
            Map.of("Assets", "iso4217:INR", "PercentageOfNpa", "xbrli:pure");
    private static final int MAX_DEPTH = 16;

    /** A duration, or an instant if {@code start} is null. */
    record Period(LocalDate start, LocalDate end) {

        boolean isYear() {
            if (start == null) {
                return false;
            }
            long days = ChronoUnit.DAYS.between(start, end);
            return days >= 350 && days <= 380;
        }
    }

    /** @param unit null for a fact without one */
    record Fact(String tag, String context, String unit, String value) {
    }

    private record Node(String namespace, String name, Map<String, String> attributes, StringBuilder text,
            List<Node> children) {

        String value() {
            return text.toString().strip();
        }

        List<Node> all(String wanted) {
            List<Node> found = new ArrayList<>();
            for (Node child : children) {
                if (child.name.equals(wanted)) {
                    found.add(child);
                }
                found.addAll(child.all(wanted));
            }
            return found;
        }
    }

    private final Map<String, Period> contexts = new HashMap<>();
    private final Set<String> declared = new HashSet<>();
    private final Map<String, String> units = new HashMap<>();
    private final List<Fact> facts = new ArrayList<>();

    private boolean older;

    private XbrlDocument() {
    }

    Map<String, Period> contexts() {
        return contexts;
    }

    boolean hasNoFigures() {
        return facts.isEmpty();
    }

    /** Whether the file uses the exchange's older taxonomy. */
    boolean isOlderLayout() {
        return older;
    }

    boolean usesUndeclaredContexts() {
        return facts.stream().anyMatch(fact -> !declared.contains(fact.context()));
    }

    /** The facts of the contexts in {@link #contexts()}. Units are given as their measures. */
    List<Fact> facts() {
        return facts.stream()
                .filter(fact -> contexts.containsKey(fact.context()))
                .map(fact -> new Fact(fact.tag(), fact.context(), measure(fact.unit()), fact.value()))
                .toList();
    }

    // A unit that was not stated is already a measure, marked so that no unit id can be taken for it.
    private String measure(String unit) {
        if (unit == null) {
            return null;
        }
        return unit.startsWith(" ") ? unit.substring(1) : units.get(unit);
    }

    static XbrlDocument parse(byte[] bytes) {
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        try {
            XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(bytes));
            XbrlDocument document = new XbrlDocument();
            document.readRoot(reader);
            // To the end, so that a broken file is not half taken.
            while (reader.hasNext()) {
                reader.next();
            }
            document.takeStatedStarts();
            return document;
        } catch (XMLStreamException e) {
            throw new XbrlRejectedException("the file is not well formed XML");
        }
    }

    private void readRoot(XMLStreamReader reader) throws XMLStreamException {
        while (reader.next() != XMLStreamConstants.START_ELEMENT) {
            if (reader.getEventType() == XMLStreamConstants.DTD) {
                throw new XbrlRejectedException("the file has a DOCTYPE");
            }
        }
        if (!INSTANCE.equals(reader.getNamespaceURI()) || !"xbrl".equals(reader.getLocalName())) {
            throw new XbrlRejectedException("the file is not an XBRL instance");
        }
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                take(node(reader, 1));
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                return;
            }
        }
    }

    /** The element the reader stands on, with all that is in it. */
    private static Node node(XMLStreamReader reader, int depth) throws XMLStreamException {
        if (depth > MAX_DEPTH) {
            throw new XbrlRejectedException("the file is nested too deeply");
        }
        Map<String, String> attributes = new HashMap<>();
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            attributes.put(reader.getAttributeLocalName(i), reader.getAttributeValue(i));
        }
        Node node = new Node(reader.getNamespaceURI(), reader.getLocalName(), attributes, new StringBuilder(),
                new ArrayList<>());
        while (true) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                node.children().add(node(reader, depth + 1));
            } else if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) {
                node.text().append(reader.getText());
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                if (node.name().equals("measure")) {
                    resolve(node, reader);
                }
                return node;
            }
        }
    }

    // A measure is a qualified name, whose prefix means what this file says it means.
    private static void resolve(Node measure, XMLStreamReader reader) {
        String text = measure.value();
        int colon = text.indexOf(':');
        if (colon > 0 && CURRENCIES.equals(reader.getNamespaceContext().getNamespaceURI(text.substring(0, colon)))) {
            measure.text().setLength(0);
            measure.text().append("iso4217:").append(text.substring(colon + 1));
        } else if (text.startsWith("iso4217:")) {
            measure.text().setLength(0);
        }
    }

    private void take(Node node) {
        if (INSTANCE.equals(node.namespace()) && node.name().equals("context")) {
            takeContext(node);
        } else if (INSTANCE.equals(node.namespace()) && node.name().equals("unit")) {
            takeUnit(node);
        } else if (node.namespace() != null && TAXONOMY.matcher(node.namespace()).matches()) {
            String context = node.attributes().get("contextRef");
            older |= node.namespace().endsWith("/in-bse-fin");
            // An empty or nil element reports nothing.
            if (context != null && !node.value().isEmpty()) {
                String unit = node.attributes().get("unitRef");
                if (unit == null && node.namespace().endsWith("/in-bse-fin")
                        && UNSTATED_UNITS.containsKey(node.name())) {
                    unit = " " + UNSTATED_UNITS.get(node.name());
                }
                facts.add(new Fact(node.name(), context, unit, node.value()));
            }
        }
    }

    // Older files date the year's context as the last quarter and state the real start as a figure in it.
    private void takeStatedStarts() {
        contexts.replaceAll((id, period) -> {
            LocalDate start = stated(id, "DateOfStartOfReportingPeriod");
            boolean agrees = period.start() != null && start != null && !start.isAfter(period.end())
                    && period.end().equals(stated(id, "DateOfEndOfReportingPeriod"));
            return agrees ? new Period(start, period.end()) : period;
        });
    }

    /** Null unless the context states exactly one date. */
    private LocalDate stated(String context, String tag) {
        List<String> values = facts.stream()
                .filter(fact -> fact.context().equals(context) && fact.tag().equals(tag))
                .map(Fact::value)
                .distinct()
                .toList();
        if (values.size() != 1) {
            return null;
        }
        try {
            return LocalDate.parse(values.get(0));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private void takeContext(Node context) {
        declared.add(context.attributes().get("id"));
        if (!context.all("segment").isEmpty() || !context.all("scenario").isEmpty()) {
            return;
        }
        LocalDate instant = date(context, "instant");
        LocalDate start = date(context, "startDate");
        LocalDate end = date(context, "endDate");
        Period period = instant != null ? new Period(null, instant) : new Period(start, end);
        if (period.end() == null || instant == null && start == null) {
            return;
        }
        if (contexts.put(context.attributes().get("id"), period) != null) {
            throw new XbrlRejectedException("a context id is used twice");
        }
    }

    private static LocalDate date(Node context, String name) {
        List<Node> found = context.all(name);
        if (found.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(found.get(0).value());
        } catch (DateTimeParseException e) {
            throw new XbrlRejectedException("a context has a date that is not yyyy-mm-dd");
        }
    }

    // "iso4217:INR", or "iso4217:INR/xbrli:shares" for a unit with a divisor.
    private void takeUnit(Node unit) {
        List<Node> numerator = unit.all("unitNumerator");
        String measures = numerator.isEmpty()
                ? measures(unit)
                : measures(numerator.get(0)) + "/" + unit.all("unitDenominator").stream()
                        .map(XbrlDocument::measures)
                        .findFirst()
                        .orElse("");
        if (units.put(unit.attributes().get("id"), measures) != null) {
            throw new XbrlRejectedException("a unit id is used twice");
        }
    }

    private static String measures(Node node) {
        return String.join("*", node.all("measure").stream().map(Node::value).toList());
    }
}
