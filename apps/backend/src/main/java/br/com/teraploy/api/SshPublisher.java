package br.com.teraploy.api;

import static br.com.teraploy.api.RuntimeAdapter.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name = "teraploy.worker.enabled", havingValue = "true")
final class SshPublisher {
    private final ObjectMapper mapper;
    private final Environment settings;
    private final Db db;
    private final SftpStaging staging;

    SshPublisher(ObjectMapper mapper, Environment settings, Db db) {
        this.mapper = mapper;
        this.settings = settings;
        this.db = db;
        this.staging = new SftpStaging(settings);
        if (!settings.getProperty("VPS_HOST", "").matches("[A-Za-z0-9][A-Za-z0-9.-]*"))
            throw new IllegalStateException("VPS_HOST inválido");
        for (String key : List.of("VPS_HOST", "VPS_KEY", "VPS_SFTP_KEY", "VPS_KNOWN_HOSTS"))
            if (settings.getProperty(key, "").isBlank())
                throw new IllegalStateException("Configure " + key);
    }

    Evidence inspect(Request req) {
        return invoke(req, Map.of("action", "inspect"));
    }

    Evidence publish(Request req, String sha, String digest, String tag, Map<String, String> env) {
        if (req.type().equals("DELETE")) return invoke(req, Map.of("action", "delete"));
        try {
            if (!staging.upload(req.projectId(), req.operationId(), env))
                return new NoChange("SFTP_STAGING_FAILED");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new NoChange("SFTP_STAGING_FAILED");
        } catch (java.io.IOException ex) {
            return new NoChange("SFTP_STAGING_FAILED");
        }
        return invoke(
                req,
                Map.of(
                        "action",
                        "publish_checked",
                        "sha",
                        sha,
                        "digest",
                        digest,
                        "tag",
                        tag,
                        "image",
                        req.repository().image(),
                        "internal",
                        req.internalPort(),
                        "external",
                        req.externalPort(),
                        "health",
                        req.healthPath(),
                        "fallback",
                        eligibleFallback(req.projectId())));
    }

    Map<String, Object> eligibleFallback(String project) {
        var row = db.one("""
                select o.container_id, o.sha, o.digest,
                       (o.config->>'internalPort')::int as internal_port,
                       o.config->>'healthPath' as health
                  from operation o
                 where o.project_id=? and o.active and o.container_id is not null
                   and o.sha is not null and o.digest is not null
                   and jsonb_typeof(o.config->'env')='array'
                   and not exists (
                       select 1 from jsonb_array_elements(o.config->'env') entry
                       where not exists (
                           select 1 from env_variable v
                            where v.project_id=o.project_id and v.key=entry->>'key'
                              and v.revision=(entry->>'revision')::int
                       )
                   )
                """, project);
        return row == null ? Map.of() : row;
    }

    private Evidence invoke(Request req, Map<String, Object> data) {
        var payload = new HashMap<>(data);
        payload.put("project", req.projectId());
        payload.put("operation", req.operationId());
        if (!"inspect".equals(data.get("action"))) {
            var operation = db.one("select generation from operation where id=? and project_id=?",
                    req.operationId(), req.projectId());
            if (operation == null) return new NoChange("OPERATION_NOT_FOUND");
            payload.put("generation", operation.get("generation"));
        }
        JsonNode result = exchange(payload, 95, 4096);
        if (result == null || !req.operationId().equals(result.path("operation").asText()))
            return new Unknown();
        if (result.path("status").asText().equals("removed")) return new Removed();
        if (result.path("status").asText().equals("stopped")) return new Stopped();
        if (result.path("status").asText().equals("failed"))
            return new NoChange("STALE_GENERATION".equals(result.path("errorCode").asText())
                    ? "STALE_GENERATION" : "VPS_FAILED");
        if (!result.path("status").asText().equals("published")) return new Unknown();
        String sha = result.path("sha").asText(), digest = result.path("digest").asText();
        if (!result.path("container").asText().matches("[0-9a-f]{64}")
                || db.one(
                                "select id from operation where id=? and expected_sha=? and"
                                    + " expected_digest=? and expected_tag=?",
                                req.operationId(),
                                sha,
                                digest,
                                result.path("tag").asText())
                        == null) return new Unknown();
        String url =
                settings.getProperty("VPS_PUBLIC_ORIGIN", "http://127.0.0.1")
                        + ":" + req.externalPort() + req.healthPath();
        db.update(
                "update operation set container_id=?,health_url=?,phase='HEALTHY' where id=?",
                result.path("container").asText(), url, req.operationId());
        return new Published(digest, sha, result.path("tag").asText());
    }

    record RemoteLogs(String text, boolean truncated, boolean stopped) {}

    RemoteLogs logs(String project, String operation, String container, int tail, List<String> redactKeys) {
        var result = exchange(
                Map.of("action", "logs_checked", "project", project, "operation", operation,
                        "container", container, "tail", tail, "redactKeys", redactKeys),
                15, 128 * 1024);
        if (result == null || !operation.equals(result.path("operation").asText())) return null;
        if ("stopped".equals(result.path("status").asText()))
            return new RemoteLogs("O contêiner da última versão publicada está parado.", false, true);
        if (!"logs".equals(result.path("status").asText())
                || !result.path("text").isTextual() || !result.path("truncated").isBoolean()) return null;
        return new RemoteLogs(result.path("text").asText(), result.path("truncated").asBoolean(), false);
    }

    private JsonNode exchange(Map<String, Object> payload, int timeout, int limit) {
        Process process = null;
        try {
            process =
                    new ProcessBuilder(
                                    "ssh",
                                    "-T",
                                    "-F",
                                    "/dev/null",
                                    "-o",
                                    "StrictHostKeyChecking=yes",
                                    "-o",
                                    "UserKnownHostsFile=" + settings.getProperty("VPS_KNOWN_HOSTS"),
                                    "-o",
                                    "BatchMode=yes",
                                    "-o",
                                    "IdentitiesOnly=yes",
                                    "-o",
                                    "ConnectTimeout=8",
                                    "-i",
                                    settings.getProperty("VPS_KEY"),
                                    "-p",
                                    settings.getProperty("VPS_PORT", "2222"),
                                    "teraploy@" + settings.getProperty("VPS_HOST"),
                                    "/usr/local/bin/teraploy-executor")
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .start();
            var input = process.getInputStream();
            var response = new CompletableFuture<byte[]>();
            Thread.startVirtualThread(() -> {
                try (input) {
                    response.complete(input.readNBytes(limit + 1));
                } catch (java.io.IOException ex) {
                    response.completeExceptionally(ex);
                }
            });
            try (var out = process.getOutputStream()) {
                mapper.writeValue(out, payload);
            }
            if (!process.waitFor(timeout, TimeUnit.SECONDS) || process.exitValue() != 0) return null;
            var result = response.get(1, TimeUnit.SECONDS);
            return result.length <= limit ? mapper.readTree(result) : null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException | java.util.concurrent.ExecutionException
                | java.util.concurrent.TimeoutException ignored) {
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
        return null;
    }
}
