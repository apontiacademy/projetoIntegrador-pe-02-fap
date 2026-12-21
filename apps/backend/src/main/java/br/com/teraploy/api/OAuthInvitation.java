package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;
import static br.com.teraploy.api.Db.*;
import static br.com.teraploy.api.SecuritySupport.requestId;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

@Component
class OAuthInvitation {
    private final Db db;
    private final AuthService auth;

    OAuthInvitation(Db db, AuthService auth) {
        this.db = db;
        this.auth = auth;
    }

    private Map<String, Object> invitation(String hash, boolean lock) {
        if (hash == null) throw invalidInvitation();
        var row =
                db.one(
                        "select id,email,team_id,role::text from invitation where"
                                + " hash=? and expires_at>now() and consumed_at is null and"
                                + " revoked_at is null"
                                + (lock ? " for update" : ""),
                        hash);
        if (row == null) throw invalidInvitation();
        return row;
    }

    private static Problem invalidInvitation() {
        return problem(401, "INVALID_CREDENTIALS", "Convite inválido ou expirado.");
    }

    void check(String token) {
        invitation(token == null ? null : Crypto.digest(token), false);
    }

    AuthService.Login accept(
            HttpServletRequest req,
            String hash,
            Collection<String> verifiedEmails,
            String displayName,
            String linkedAction,
            Consumer<String> link,
            Predicate<String> matchesExistingLink) {
        return db.write(
                () -> {
                    var invite = invitation(hash, true);
                    String address = str(invite, "email");
                    if (verifiedEmails.stream().noneMatch(address::equalsIgnoreCase))
                        throw problem(
                                403,
                                "INVITATION_EMAIL_MISMATCH",
                                "Autorize a conta com o e-mail verificado que recebeu o convite.");
                    var existing = db.one("select id,active from app_user where email=?", address);
                    String uid;
                    if (existing == null) {
                        uid = newId();
                        db.update(
                                "insert into app_user(id,email,email_verified,display_name) values(?,?,true,?)",
                                uid,
                                address,
                                displayName);
                        link.accept(uid);
                    } else {
                        uid = str(existing, "id");
                        if (!flag(existing, "active") || !matchesExistingLink.test(uid))
                            throw problem(
                                    409,
                                    "INVITATION_EXISTING_ACCOUNT",
                                    "Entre na sua conta do Teraploy antes de aceitar este convite.");
                        if (displayName != null)
                            db.update("update app_user set display_name=? where id=?", displayName, uid);
                    }
                    String team = str(invite, "teamId");
                    db.update(
                            "insert into membership(team_id,user_id,role) values(?,?,cast(? as team_role))",
                            team,
                            uid,
                            str(invite, "role"));
                    db.update("update invitation set consumed_at=now() where hash=?", hash);
                    db.audit(requestId(req), uid, team, str(invite, "id"), "INVITATION_ACCEPTED", "SUCCESS");
                    if (existing == null)
                        db.audit(requestId(req), uid, team, uid, linkedAction, "SUCCESS");
                    return auth.invitedOAuthLogin(req, uid);
                });
    }
}
