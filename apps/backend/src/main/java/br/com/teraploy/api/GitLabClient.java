package br.com.teraploy.api;

import static br.com.teraploy.api.Api.problem;
import static br.com.teraploy.api.GitHubClient.encode;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;

@Component
class GitLabClient {
    private static final String ORIGIN = "https://gitlab.com";

    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final ObjectMapper json;
    private final String clientId;
    private final String secret;
    private final String callback;

    GitLabClient(Environment env, ObjectMapper json, Crypto crypto) {
        this.json = json;
        clientId = env.getProperty("GITLAB_CLIENT_ID", "");
        secret = env.getProperty("GITLAB_CLIENT_SECRET", "");
        callback = crypto.origin + "/?provider=gitlab";
    }

    boolean configured() {
        return !clientId.isBlank() && !secret.isBlank();
    }

    String authorize(OAuthFlows.Authorization flow, boolean invite) {
        return ORIGIN + "/oauth/authorize?response_type=code&client_id=" + encode(clientId)
                + "&redirect_uri=" + encode(callback)
                + "&scope=" + encode(invite ? "openid profile email" : "openid profile")
                + "&state=" + flow.state()
                + "&code_challenge_method=S256&code_challenge=" + flow.challenge();
    }

    JsonNode identity(String code, String verifier) {
        var result =
                send(
                        request("/oauth/token")
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                "grant_type=authorization_code&client_id=" + encode(clientId)
                                                        + "&client_secret=" + encode(secret)
                                                        + "&code=" + encode(code)
                                                        + "&redirect_uri=" + encode(callback)
                                                        + "&code_verifier=" + encode(verifier)))
                                .build());
        String token = result.path("access_token").asText();
        if (token.isBlank())
            throw problem(403, "GITLAB_AUTH", "Não foi possível autorizar a conta GitLab.");
        return send(request("/oauth/userinfo").header("Authorization", "Bearer " + token).GET().build());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(ORIGIN + path))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json");
    }

    private JsonNode send(HttpRequest req) {
        try {
            var response = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 429)
                throw problem(429, "GITLAB_LIMIT", "Limite de requisições do GitLab atingido.");
            if (response.statusCode() / 100 == 4)
                throw problem(403, "GITLAB_AUTH", "Não foi possível autorizar a conta GitLab.");
            if (response.statusCode() / 100 == 2) {
                var result = json.readTree(response.body());
                if (result != null && result.isObject()) return result;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
        }
        throw problem(502, "GITLAB_UNAVAILABLE", "GitLab indisponível.");
    }
}
