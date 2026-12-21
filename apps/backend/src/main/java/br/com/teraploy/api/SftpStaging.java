package br.com.teraploy.api;

import org.springframework.core.env.Environment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

final class SftpStaging {
    private static final int MAX_BYTES = 1024 * 1024;
    private final Environment settings;

    SftpStaging(Environment settings) {
        this.settings = settings;
    }

    boolean upload(String project, String operation, Map<String, String> env)
            throws IOException, InterruptedException {
        String target = UUID.fromString(project) + "-" + UUID.fromString(operation) + ".env";
        String temporary = target + "." + UUID.randomUUID() + ".part";
        var content = new StringBuilder();
        for (var entry : env.entrySet()) {
            String key = entry.getKey(), value = entry.getValue();
            if (!key.matches(ProjectsService.ENV_KEY) || value.indexOf(0) >= 0
                    || value.contains("\n") || value.contains("\r")) return false;
            content.append(key).append('=').append(value).append('\n');
        }
        byte[] bytes = content.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) return false;

        Path file = Files.createTempFile(
                Path.of("/tmp"), "teraploy-env-", ".env",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Process process = null;
        try {
            Files.write(file, bytes);
            process = new ProcessBuilder(
                            "sftp", "-b", "-", "-F", "/dev/null",
                            "-o", "StrictHostKeyChecking=yes",
                            "-o", "UserKnownHostsFile=" + settings.getProperty("VPS_KNOWN_HOSTS"),
                            "-o", "BatchMode=yes", "-o", "IdentitiesOnly=yes",
                            "-o", "ConnectTimeout=8",
                            "-i", settings.getProperty("VPS_SFTP_KEY"),
                            "-P", settings.getProperty("VPS_SFTP_PORT", "2223"),
                            "teraploy@" + settings.getProperty("VPS_HOST"))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            try (var commands = process.getOutputStream()) {
                String batch = "put " + file + " /incoming/" + temporary + "\n"
                        + "rename /incoming/" + temporary + " /incoming/" + target + "\n";
                commands.write(batch.getBytes(StandardCharsets.UTF_8));
            }
            return process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0;
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            Files.deleteIfExists(file);
        }
    }
}
