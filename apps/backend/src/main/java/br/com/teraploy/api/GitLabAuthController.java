package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;
import static br.com.teraploy.api.Db.str;
import static br.com.teraploy.api.SecuritySupport.requestId;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping(Api.PREFIX + "/gitlab")
class GitLabAuthController {
    private final GitLabClient gitlab;
    private final AuthService auth;
    private final AuthController controller;
    private final Db db;
    private final SecuritySupport security;
    private final OAuthFlows flows;
    private final OAuthInvitation invitations;

    GitLabAuthController(
            GitLabClient gitlab,
            AuthService auth,
            AuthController controller,
            Db db,
            SecuritySupport security,
            OAuthFlows flows,
            OAuthInvitation invitations) {
        this.gitlab = gitlab;
        this.auth = auth;
        this.controller = controller;
        this.db = db;
        this.security = security;
        this.flows = flows;
        this.invitations = invitations;
    }

    @PostMapping("/start")
    Object start(HttpServletRequest req, @RequestBody @Valid OAuthFlows.Start input) {
        security.rate("gitlab:" + req.getRemoteAddr(), 30);
        if (!gitlab.configured())
            throw problem(503, "GITLAB_DISABLED", "A integração GitLab ainda não foi configurada.");
        String uid = null;
        boolean invite = input.purpose().equals("invitation");
        switch (input.purpose()) {
            case "invitation" -> invitations.check(input.invitationToken());
            case "link" -> {
                var actor = security.actor(req);
                auth.confirmPassword(actor, input.password());
                uid = actor.id();
            }
            case "login" -> {}
            default -> throw invalidInput();
        }
        return Map.of("url", gitlab.authorize(flows.start(req, "gitlab", input, uid), invite));
    }

    @PostMapping("/complete")
    Object complete(HttpServletRequest req, HttpServletResponse res, @RequestBody @Valid OAuthFlows.Callback callback) {
        var flow = flows.consume(req, "gitlab", callback);
        String uid = str(flow, "userId");
        if (uid != null && !security.actor(req).id().equals(uid)) throw missing();
        var identity = gitlab.identity(callback.code(), flows.verifier(callback, flow));
        String subject = identity.path("sub").asText();
        String login = identity.path("preferred_username").asText();
        if (subject.isBlank() || login.isBlank())
            throw problem(403, "GITLAB_AUTH", "O GitLab não confirmou a identidade.");
        if (flow.get("purpose").equals("invitation")) {
            var verified = identity.path("email_verified");
            var emails = verified.isBoolean() && verified.booleanValue()
                    ? List.of(identity.path("email").asText()) : List.<String>of();
            return controller.writeLogin(res, invitations.accept(
                    req, str(flow, "invitationHash"), emails, null, "GITLAB_LINKED",
                    userId -> link(userId, subject, login),
                    userId -> db.one("select user_id from gitlab_account where user_id=? and gitlab_id=?", userId, subject) != null));
        }
        if (uid == null) {
            var result = db.write(() -> {
                var account = db.one("select user_id from gitlab_account where gitlab_id=?", subject);
                if (account == null)
                    throw problem(401, "INVALID_CREDENTIALS", "Credenciais inválidas.");
                return auth.invitedOAuthLogin(req, str(account, "userId"));
            });
            return controller.writeLogin(res, result);
        }
        return db.write(() -> {
            if (!security.actor(req).id().equals(uid)) throw missing();
            link(uid, subject, login);
            db.audit(requestId(req), uid, null, uid, "GITLAB_LINKED", "SUCCESS");
            return Map.of("step", "linked");
        });
    }

    private void link(String uid, String subject, String login) {
        if (db.update(
                "insert into gitlab_account(user_id,gitlab_id,login) values(?,?,?) on conflict do nothing",
                uid, subject, login) != 1)
            throw problem(409, "GITLAB_CONFLICT", "A conta GitLab já está vinculada.");
    }

    @GetMapping("/account")
    Object status(HttpServletRequest req) {
        var row = db.one("select login from gitlab_account where user_id=?", security.actor(req).id());
        return row == null ? Map.of("connected", false)
                : Map.of("login", str(row, "login"), "connected", true);
    }

    record Unlink(@NotBlank @Size(max = 128) String password) {}

    @DeleteMapping("/account")
    Object unlink(HttpServletRequest req, @RequestBody @Valid Unlink input) {
        return db.write(() -> {
            var actor = security.actor(req);
            auth.confirmPassword(actor, input.password());
            String uid = actor.id();
            db.update("delete from gitlab_account where user_id=?", uid);
            db.update("delete from github_flow where user_id=? and provider='gitlab'", uid);
            db.audit(requestId(req), uid, null, uid, "GITLAB_UNLINKED", "SUCCESS");
            return Map.of("connected", false);
        });
    }
}
