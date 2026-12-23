package com.financeengine.architecture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds SQL that names another module's schema, which ArchUnit cannot see inside strings.
 * A guard against mistakes, not a security control.
 */
final class SchemaScan {

    // The SQL that can stand directly before a schema name. "on" and "using" count only as part of
    // their statement, because both are common words in comments.
    private static final String BEFORE_SCHEMA = String.join("|",
            "from",
            "join",
            "into",
            "references",
            "truncate",
            "update(?:\\s+only)?",
            "table(?:\\s+if(?:\\s+not)?\\s+exists)?",
            "index(?:\\s+concurrently)?(?:\\s+if\\s+not\\s+exists)?(?:\\s+\\w+)?\\s+on(?:\\s+only)?",
            "delete\\s+from\\s+[\\w.]+(?:\\s+(?:as\\s+)?\\w+)?\\s+using");

    // Earlier entries of a comma join: a table, with an optional alias, then the comma.
    private static final String LISTED_TABLES =
            "(?:[\\w.\"\\\\]+(?:\\s+(?:as\\s+)?\"?\\w+\"?)?\\s*,\\s*)+";

    private static final String BEFORE_LIST = String.join("|",
            "from",
            "delete\\s+from\\s+[\\w.]+(?:\\s+(?:as\\s+)?\\w+)?\\s+using");

    private SchemaScan() {
    }

    /**
     * @param sourceRoot directory of the base package, holding one directory per module
     * @param migrationRoot directory holding one migration directory per module; may not exist yet
     * @return one "file: match" entry for each reference to a foreign schema
     */
    static List<String> violations(Path sourceRoot, Path migrationRoot) {
        if (!Files.isDirectory(sourceRoot)) {
            throw new IllegalArgumentException("No source directory at " + sourceRoot.toAbsolutePath());
        }
        return ModuleRules.MODULES.stream()
                .flatMap(module -> Stream.concat(
                        scan(sourceRoot, module, ".java"),
                        scan(migrationRoot, module, ".sql")))
                .toList();
    }

    private static Stream<String> scan(Path root, String module, String extension) {
        Path directory = root.resolve(module);
        if (!Files.isDirectory(directory)) {
            return Stream.empty();
        }
        Pattern foreignReference = foreignReference(module);
        try (Stream<Path> paths = Files.walk(directory)) {
            return paths.filter(path -> path.toString().endsWith(extension))
                    .sorted()
                    .flatMap(path -> matches(root, path, foreignReference))
                    .toList()
                    .stream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Pattern foreignReference(String module) {
        // web owns no data, so it has no schema and every schema is foreign to it.
        String schemas = String.join("|", ModuleRules.MODULES.stream()
                .filter(other -> !other.equals("web") && !other.equals(module))
                .toList());
        // A quoted name may be escaped, as it is inside an ordinary Java string.
        String quote = "(?:\\\\?\")?";
        String qualifier = quote + "(?:" + schemas + ")" + quote + "\\.";
        String afterKeyword = "\\b(?:" + BEFORE_SCHEMA + ")\\s+" + qualifier;
        // A table must follow the dot, so that a sentence ending in a module name, or one naming its
        // api or internal package, is not mistaken for a comma join.
        String inCommaJoin = "\\b(?:" + BEFORE_LIST + ")\\s+" + LISTED_TABLES + qualifier
                + "(?!(?:api|internal)\\b)(?=[\\w\"\\\\])";
        String inSequenceCall = "\\b(?:nextval|currval|setval)\\s*\\(\\s*'" + qualifier;
        String inRegclassCast = "'" + qualifier + "[\\w.\"\\\\]+'\\s*::\\s*regclass\\b";
        return Pattern.compile(
                String.join("|", afterKeyword, inCommaJoin, inSequenceCall, inRegclassCast),
                Pattern.CASE_INSENSITIVE);
    }

    private static Stream<String> matches(Path root, Path file, Pattern pattern) {
        String name = root.relativize(file).toString().replace('\\', '/');
        try {
            return pattern.matcher(Files.readString(file)).results()
                    .map(match -> name + ": " + match.group().replaceAll("\\s+", " "))
                    .toList()
                    .stream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
