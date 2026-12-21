package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;
import static br.com.teraploy.api.Db.*;

import com.fasterxml.jackson.databind.*;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

@Component
class GitHubClient {
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final ObjectMapper json;
    final String clientId;
    private final String secret;
    private final Crypto crypto;
    private final Db db;

    GitHubClient(Environment env, ObjectMapper json, Crypto crypto, Db db) {
        this.json = json;
        this.crypto = crypto;
        this.db = db;
        clientId = env.getProperty("GITHUB_CLIENT_ID", "");
        secret = env.getProperty("GITHUB_CLIENT_SECRET", "");
    }

    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    boolean configured() {
        return !clientId.isBlank() && !secret.isBlank();
    }

    String exchange(String code, String verifier, boolean repositories) {
        var result =
                send(
                        "https://github.com/login/oauth/access_token",
                        null,
                        Map.of(
                                "client_id",
                                clientId,
                                "client_secret",
                                secret,
                                "code",
                                code,
                                "redirect_uri",
                                crypto.origin + "/",
                                "code_verifier",
                                verifier));
        String token = result.path("access_token").asText();
        if (token.isBlank()) throw reconnect();
        if (repositories
                && !Arrays.asList(result.path("scope").asText().split("[, ]+")).contains("repo"))
            throw problem(
                    403,
                    "GITHUB_SCOPE",
                    "Autorize o acesso a repositórios privados para continuar.");
        return token;
    }

    static Problem reconnect() {
        return problem(409, "GITHUB_RECONNECT", "Conecte novamente a conta do GitHub.");
    }

    String token(String uid) {
        var account =
                db.one(
                        "select credential from github_account where user_id=? and credential is"
                                + " not null",
                        uid);
        if (account == null) throw reconnect();
        return crypto.decrypt("github:" + uid, str(account, "credential"));
    }

    JsonNode get(String token, String path) {
        return api(token, path, null);
    }

    Set<String> verifiedEmails(String token) {
        var emails = new HashSet<String>();
        for (int page = 1; page <= 10; page++) {
            var rows = get(token, "user/emails?per_page=100&page=" + page);
            if (!rows.isArray()) throw reconnect();
            for (var row : rows) {
                if (row.path("verified").isBoolean() && row.path("verified").asBoolean()
                        && row.path("email").isTextual())
                    emails.add(row.path("email").asText());
            }
            if (rows.size() < 100) break;
        }
        return emails;
    }

    JsonNode api(String token, String path, Object body) {
        return send("https://api.github.com/" + path, token, body);
    }

    private JsonNode send(String url, String token, Object body) {
        try {
            var req =
                    HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(15))
                            .header("Accept", "application/json")
                            .header("User-Agent", "Teraploy");
            if (token != null)
                req.header("Authorization", "Bearer " + token)
                        .header("X-GitHub-Api-Version", "2026-03-10");
            if (body != null)
                req.header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            var response = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 401) throw reconnect();
            if (status == 429
                    || status == 403
                            && response.headers()
                                    .firstValue("x-ratelimit-remaining")
                                    .orElse("")
                                    .equals("0")) {
                int delay =
                        response.headers().firstValueAsLong("retry-after").stream()
                                .mapToInt(v -> (int) v)
                                .findFirst()
                                .orElse(60);
                throw new Problem(
                        429, "GITHUB_LIMIT", "Limite do GitHub atingido.", Math.max(delay, 60));
            }
            if (status == 403 || status == 404 || status == 422)
                throw problem(
                        403,
                        "GITHUB_ACCESS",
                        "Confira o consentimento, as políticas da organização, a branch e o"
                                + " workflow.");
            if (status / 100 == 2)
                return response.body().isBlank()
                        ? json.createObjectNode()
                        : json.readTree(response.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException ignored) {
        }
        throw problem(502, "GITHUB_UNAVAILABLE", "GitHub indisponível.");
    }

    JsonNode writable(String token, int id) {
        var repo = get(token, "repositories/" + id);
        if (id <= 0
                || repo.path("id").asLong() != id
                || !repo.path("permissions").path("push").asBoolean()
                || repo.path("archived").asBoolean())
            throw problem(403, "GITHUB_WRITE", "Sem acesso de escrita no GitHub.");
        return repo;
    }

    void checkWritableRepository(String token, int id, String fullName) {
        if (!writable(token, id).path("full_name").asText().equalsIgnoreCase(fullName))
            throw problem(409, "GITHUB_REPOSITORY_MISMATCH",
                    "O nome do repositório no GitHub mudou. Revise a aprovação da equipe.");
    }

    JsonNode workflow(String token, int id, String file) {
        String name = writable(token, id).path("full_name").asText();
        var flow = get(token, "repos/" + name + "/actions/workflows/" + encode(file));
        if (!flow.path("path").asText().equals(".github/workflows/" + file)
                || !flow.path("state").asText().equals("active")
                || flow.path("id").asLong() <= 0)
            throw problem(409, "WORKFLOW_UNAVAILABLE", "Workflow de publicação indisponível.");
        return flow;
    }
}
