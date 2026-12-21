package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;
import static br.com.teraploy.api.Db.*;
import static br.com.teraploy.api.GitHubClient.*;
import static br.com.teraploy.api.SecuritySupport.requestId;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping(Api.PREFIX + "/github")
class GitHubAuthController {
    private final GitHubClient github;
    private final AuthService auth;
    private final AuthController controller;
    private final Db db;
    private final Crypto crypto;
    private final SecuritySupport security;
    private final OAuthFlows flows;
    private final OAuthInvitation invitations;

    GitHubAuthController(
            GitHubClient github,
            AuthService auth,
            AuthController controller,
            Db db,
            Crypto crypto,
            SecuritySupport security,
            OAuthFlows flows,
            OAuthInvitation invitations) {
        this.github = github;
        this.auth = auth;
        this.controller = controller;
        this.db = db;
        this.crypto = crypto;
        this.security = security;
        this.flows = flows;
        this.invitations = invitations;
    }

    @PostMapping("/start")
    Object start(HttpServletRequest req, @RequestBody @Valid OAuthFlows.Start input) {
        security.rate("github:" + req.getRemoteAddr(), 30);
        if (!github.configured())
            throw problem(503, "GITHUB_DISABLED", "A integração GitHub ainda não foi configurada.");
        String uid = null;
        boolean repos = input.purpose().equals("repositories");
        boolean invite = input.purpose().equals("invitation");
        if (invite) invitations.check(input.invitationToken());
        else if (!input.purpose().equals("login")) {
            var actor = security.actor(req);
            uid = actor.id();
            if (!repos) auth.confirmPassword(actor, input.password());
            else if (db.one("select user_id from github_account where user_id=?", uid) == null)
                throw reconnect();
        }
        var flow = flows.start(req, "github", input, uid);
        String scope = repos ? "repo" : invite ? "read:user user:email" : "read:user";
        return Map.of(
                "url",
                "https://github.com/login/oauth/authorize?client_id="
                        + encode(github.clientId)
                        + "&redirect_uri="
                        + encode(crypto.origin + "/")
                        + "&state="
                        + flow.state()
                        + "&scope="
                        + encode(scope)
                        + "&code_challenge_method=S256&code_challenge="
                        + flow.challenge());
    }

    @PostMapping("/complete")
    Object complete(
            HttpServletRequest req,
            HttpServletResponse res,
            @RequestBody @Valid OAuthFlows.Callback callback) {
        var flow = flows.consume(req, "github", callback);
        String uid = str(flow, "userId");
        if (uid != null && !security.actor(req).id().equals(uid)) throw missing();
        boolean repos = flow.get("purpose").equals("repositories");
        String token =
                github.exchange(
                        callback.code(),
                        flows.verifier(callback, flow),
                        repos);
        var user = github.get(token, "user");
        long gid = user.path("id").asLong();
        String login = user.path("login").asText();
        if (gid <= 0 || login.isBlank()) throw reconnect();
        if (flow.get("purpose").equals("invitation")) {
            String displayName = user.path("name").asText("").strip();
            var result = controller.writeLogin(
                    res,
                    invitations.accept(
                            req,
                            str(flow, "invitationHash"),
                            github.verifiedEmails(token),
                            displayName.isEmpty() ? null : displayName,
                            "GITHUB_LINKED",
                            id -> link(id, gid, login),
                            id -> db.one("select user_id from github_account where user_id=? and github_id=?", id, gid) != null));
            var response = new HashMap<>(result);
            response.put("githubInvitation", true);
            return response;
        }
        if (uid == null) return controller.writeLogin(res, auth.githubLogin(req, gid));
        if (repos && !github.get(token, "user/repos?per_page=1").isArray()) throw reconnect();
        return db.write(
                () -> {
                    if (!security.actor(req).id().equals(uid)) throw missing();
                    if (repos) {
                        int count =
                                db.update(
                                            "update github_account set credential=?,login=? where"
                                                    + " user_id=? and github_id=?",
                                            crypto.encrypt("github:" + uid, token),
                                            login,
                                            uid,
                                            gid);
                        if (count != 1) throw conflict();
                    } else link(uid, gid, login);
                    db.audit(
                            requestId(req),
                            uid,
                            null,
                            uid,
                            repos ? "GITHUB_CONNECTED" : "GITHUB_LINKED",
                            "SUCCESS");
                    return Map.of("step", repos ? "repositoriesConnected" : "linked");
                });
    }

    private void link(String uid, long githubId, String login) {
        if (db.update(
                        "insert into github_account(user_id,github_id,login)"
                                + " values(?,?,?) on conflict do nothing",
                        uid,
                        githubId,
                        login)
                != 1) throw conflict();
    }

    private static Problem conflict() {
        return problem(409, "GITHUB_CONFLICT", "A conta não corresponde ao vínculo ou já está vinculada.");
    }

    @GetMapping("/account")
    Object status(HttpServletRequest req) {
        var row =
                db.one(
                        "select login,credential is not null as connected from github_account where"
                                + " user_id=?",
                        security.actor(req).id());
        return row == null ? Map.of("connected", false) : row;
    }

    record Unlink(@NotBlank @Size(max = 128) String password) {}

    @DeleteMapping("/account")
    Object unlink(HttpServletRequest req, @RequestBody @Valid Unlink input) {
        auth.confirmPassword(security.actor(req), input.password());
        return db.write(
                () -> {
                    String uid = security.actor(req).id();
                    db.update("delete from github_account where user_id=?", uid);
                    db.update("delete from github_flow where user_id=? and provider='github'", uid);
                    db.update("delete from repository_request where user_id=?", uid);
                    db.audit(requestId(req), uid, null, uid, "GITHUB_UNLINKED", "SUCCESS");
                    return Map.of("connected", false);
                });
    }
}
