package br.com.teraploy.api;

import static br.com.teraploy.api.Api.problem;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.*;

import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

@Component
class OAuthFlows {
    record Start(
            @NotNull @Pattern(regexp = "login|link|repositories|invitation") String purpose,
            @Size(max = 128) String password,
            @Pattern(regexp = Crypto.TOKEN_PATTERN) String invitationToken) {}

    record Callback(
            @NotBlank @Size(max = 512) String code,
            @NotNull @Pattern(regexp = Crypto.TOKEN_PATTERN) String state) {}

    record Authorization(String state, String challenge) {}

    private final Db db;
    private final Crypto crypto;
    private final SecuritySupport security;

    OAuthFlows(Db db, Crypto crypto, SecuritySupport security) {
        this.db = db;
        this.crypto = crypto;
        this.security = security;
    }

    Authorization start(HttpServletRequest req, String provider, Start input, String uid) {
        String state = Crypto.token();
        String verifier = Crypto.token();
        db.update(
                "insert into github_flow(state_hash,browser_hash,verifier,user_id,purpose,"
                        + "provider,invitation_hash) values(?,?,?,?,?,?,?)",
                Crypto.digest(state),
                browser(req),
                crypto.encrypt("oauth:" + state, verifier),
                uid,
                input.purpose(),
                provider,
                input.invitationToken() == null ? null : Crypto.digest(input.invitationToken()));
        String challenge =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(HexFormat.of().parseHex(Crypto.digest(verifier)));
        return new Authorization(state, challenge);
    }

    Map<String, Object> consume(HttpServletRequest req, String provider, Callback callback) {
        var flow =
                db.one(
                        "delete from github_flow where state_hash=? and browser_hash=? and"
                                + " provider=? and expires_at>now() returning *",
                        Crypto.digest(callback.state()),
                        browser(req),
                        provider);
        if (flow == null)
            throw problem(
                    403,
                    provider.equals("github") ? "GITHUB_STATE" : "GITLAB_STATE",
                    "Autorização inválida ou expirada.");
        return flow;
    }

    String verifier(Callback callback, Map<String, Object> flow) {
        return crypto.decrypt("oauth:" + callback.state(), Db.str(flow, "verifier"));
    }

    private String browser(HttpServletRequest req) {
        return Crypto.digest(
                security.cookie(req, security.contextCookie())
                        + "."
                        + security.cookie(req, security.sessionCookie()));
    }
}
