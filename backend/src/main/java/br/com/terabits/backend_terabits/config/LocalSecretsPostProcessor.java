package br.com.terabits.backend_terabits.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;

/**
 * Lê backend/.secrets.properties (fora do Git) e gera, na primeira execução, as chaves que
 * ainda não existem. Variáveis de ambiente continuam tendo prioridade.
 */
public class LocalSecretsPostProcessor implements EnvironmentPostProcessor {

    private static final Path FILE = Path.of(".secrets.properties");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        try {
            Properties stored = new Properties();
            if (Files.exists(FILE)) {
                try (var reader = Files.newBufferedReader(FILE)) {
                    stored.load(reader);
                }
            }
            StringBuilder generated = new StringBuilder();
            for (String key : new String[] {"JWT_SECRET", "AES_MASTER_KEY", "GITHUB_WEBHOOK_SECRET"}) {
                if (environment.getProperty(key) == null && !stored.containsKey(key)) {
                    byte[] random = new byte[32];
                    new SecureRandom().nextBytes(random);
                    String value = HexFormat.of().formatHex(random);
                    stored.setProperty(key, value);
                    generated.append('\n').append(key).append('=').append(value);
                }
            }
            if (!generated.isEmpty()) {
                Files.writeString(FILE, generated.append('\n'), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            Map<String, Object> values = new HashMap<>();
            stored.stringPropertyNames().forEach(k -> values.put(k, stored.getProperty(k)));
            environment.getPropertySources().addLast(new MapPropertySource("segredos-locais", values));
        } catch (IOException e) {
            throw new UncheckedIOException("Não foi possível ler ou gravar " + FILE, e);
        }
    }
}
