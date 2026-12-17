package br.com.terabits.backend_terabits.infrastructure.github;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** URL pela qual o GitHub alcança o webhook: PUBLIC_URL ou o arquivo gravado pelo script do túnel. */
@Component
public class PublicUrlProvider {

    private final String configured;
    private final Path file;

    public PublicUrlProvider(@Value("${terabits.public-url:}") String configured,
                             @Value("${terabits.public-url-file:../infra/.public-url}") String file) {
        this.configured = configured;
        this.file = Path.of(file);
    }

    public Optional<String> get() {
        String url = configured;
        if (url.isBlank() && Files.exists(file)) {
            try {
                url = Files.readString(file);
            } catch (IOException e) {
                return Optional.empty();
            }
        }
        url = url.trim().replaceAll("/+$", "");
        return url.isEmpty() ? Optional.empty() : Optional.of(url);
    }
}
