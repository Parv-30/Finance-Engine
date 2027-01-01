package com.financeengine.interests.internal.topics;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;

final class ResourceFiles {

    private ResourceFiles() {
    }

    static <T> T read(String path, Function<Reader, T> parse) {
        var resource = new EncodedResource(new ClassPathResource(path), StandardCharsets.UTF_8);
        try (Reader reader = resource.getReader()) {
            return parse.apply(reader);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + path, e);
        }
    }
}
