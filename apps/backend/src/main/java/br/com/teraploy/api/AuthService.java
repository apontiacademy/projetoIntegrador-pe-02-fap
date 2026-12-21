package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;
import static br.com.teraploy.api.Db.*;
import static br.com.teraploy.api.SecuritySupport.requestId;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

@Service
final class AuthService {
    private static final SecureRandom RANDOM = new SecureRandom();

    record Login(String challenge, boolean setupRequired, boolean emailAvailable) {}

    record Verified(String session, List<String> recoveryCodes) {}

    private final Db db;
    private final Crypto crypto;
    private final SecuritySupport security;
    private final PasswordEncoder passwords;
    private final MfaEmailDelivery emailDelivery;
    private final String dummy;

    AuthService(
            Db db,
            Crypto crypto,
            SecuritySupport security,
            PasswordEncoder passwords,
            MfaEmailDelivery emailDelivery) {
        this.db = db;
        this.crypto = crypto;
        this.security = security;
        this.passwords = passwords;
        this.emailDelivery = emailDelivery;
        this.dummy = passwords.encode(Crypto.token());
    }

    static String email(String raw) {
        return raw.strip().toLowerCase(Locale.ROOT);
    }

    private static Problem invalid() {
        return problem(401, "INVALID_CREDENTIALS", "Credenciais inválidas ou expiradas.");
    }

    Login login(HttpServletRequest req, String rawEmail, String password) {
        String address = email(rawEmail);
        security.rate("login-ip:" + req.getRemoteAddr(), 40);
        security.rate("login-email:" + address, 12);
        var candidate =
                db.one(
                        "select id,password_hash,auth_version,active from app_user where email=?",
                        address);
        String encoded = candidate == null ? null : str(candidate, "passwordHash");
        boolean valid = passwords.matches(password, encoded == null ? dummy : encoded);
        if (!valid || encoded == null || !flag(candidate, "active")) {
            db.audit(
                    requestId(req),
                    candidate == null ? null : str(candidate, "id"),
                    null,
                    null,
                    "LOGIN",
                    "DENIED");
            throw invalid();
        }
        return loginVerified(req, candidate);
    }

    Login githubLogin(HttpServletRequest req, long githubId) {
        return db.write(
                () -> {
                    var user =
                            db.one(
                                    "select u.id,u.auth_version from app_user u join github_account"
                                        + " g on g.user_id=u.id where g.github_id=? and u.active",
                                    githubId);
                    if (user == null) throw invalid();
                    return loginVerified(req, user);
                });
    }

    Login invitedOAuthLogin(HttpServletRequest req, String uid) {
        return db.write(
                () -> {
                    var user =
                            db.one("select id,auth_version from app_user where id=? and active", uid);
                    if (user == null) throw invalid();
                    return loginVerified(req, user);
                });
    }

    void confirmPassword(Actor actor, String password) {
        security.rate("link:" + actor.id(), 6);
        var user = db.one("select password_hash from app_user where id=? and active", actor.id());
        String encoded = user == null ? null : str(user, "passwordHash");
        if (encoded == null || password == null || !passwords.matches(password, encoded))
            throw invalid();
    }

    private Login loginVerified(HttpServletRequest req, Map<String, Object> candidate) {
        return db.write(
                () -> {
                    String uid = str(candidate, "id");
                    var user = db.one("select * from app_user where id=?", uid);
                    if (user == null
                            || !flag(user, "active")
                            || num(user, "authVersion") != num(candidate, "authVersion"))
                        throw invalid();
                    String old = security.cookie(req, security.sessionCookie());
                    if (!old.isEmpty())
                        db.update("delete from session where hash=?", Crypto.digest(old));
                    String challenge = Crypto.token();
                    db.update("delete from challenge where user_id=?", uid);
                    db.update(
                            "insert into challenge(hash,user_id,expires_at) values"
                                    + " (?,?,now()+interval '5 minutes')",
                            Crypto.digest(challenge),
                            uid);
                    db.audit(requestId(req), uid, null, null, "LOGIN", "MFA_REQUIRED");
                    return new Login(challenge, user.get("mfaSecret") == null, emailAvailable(user));
                });
    }

    private String session(String uid) {
        String raw = Crypto.token();
        db.update(
                "insert into session(hash,user_id,mfa,expires_at) values (?,?,true,now()+interval '8"
                        + " hours')",
                Crypto.digest(raw),
                uid);
        return raw;
    }

    private Map<String, Object> challenge(String hash) {
        var record =
                db.one(
                        """
                        select c.hash,c.user_id,c.pending_seed,c.email_code_hash,
                            c.email_code_expires_at>now() as email_code_valid,
                            u.email,u.email_verified,u.mfa_secret,u.mfa_step
                        from challenge c join app_user u on u.id=c.user_id
                        where c.hash=? and c.expires_at>now() and u.active
                        """,
                        hash);
        if (record == null) throw invalid();
        return record;
    }

    private boolean emailAvailable(Map<String, Object> user) {
        return user.get("mfaSecret") == null
                && flag(user, "emailVerified")
                && emailDelivery.available();
    }

    private String emailCodeHash(String challengeHash, String code) {
        return crypto.sign("mfa-email", challengeHash + "." + code);
    }

    private record EmailCode(String address, String code, String hash) {}

    void sendEmailCode(String raw) {
        String hash = Crypto.digest(raw);
        EmailCode pending =
                db.write(
                        () -> {
                            var record = challenge(hash);
                            if (!emailAvailable(record))
                                throw problem(
                                        403,
                                        "MFA_EMAIL_UNAVAILABLE",
                                        "Use um aplicativo autenticador para concluir o acesso.");
                            security.rate("mfa-email-send:" + str(record, "userId"), 4);
                            String code;
                            String digest;
                            do {
                                code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
                                digest = emailCodeHash(hash, code);
                            } while (Crypto.same(digest, str(record, "emailCodeHash")));
                            int updated =
                                    db.update(
                                    """
                                    update challenge set email_code_hash=?,email_sent_at=now(),
                                        email_code_expires_at=least(expires_at,now()+interval '3 minutes')
                                    where hash=? and (email_sent_at is null
                                        or email_sent_at<=now()-interval '30 seconds')
                                    """,
                                    digest,
                                    hash);
                            if (updated != 1)
                                throw new Problem(
                                        429,
                                        "MFA_EMAIL_COOLDOWN",
                                        "Aguarde antes de pedir outro código.", 30);
                            return new EmailCode(str(record, "email"), code, digest);
                        });
        if (!emailDelivery.send(pending.address(), pending.code())) {
            db.update(
                    """
                    update challenge set email_code_hash=null,email_code_expires_at=null
                    where hash=? and email_code_hash=?
                    """,
                    hash,
                    pending.hash());
            throw problem(
                    503,
                    "MFA_EMAIL_UNAVAILABLE",
                    "Não foi possível enviar o código. Tente novamente ou use um aplicativo autenticador.");
        }
    }

    Verified verifyEmailCode(HttpServletRequest req, String raw, String code) {
        String hash = Crypto.digest(raw);
        security.rate("mfa:" + hash, 8);
        Verified verified =
                db.write(
                        () -> {
                            var record = challenge(hash);
                            String uid = str(record, "userId");
                            security.rate("mfa-email-verify:" + uid, 12);
                            if (!emailAvailable(record)
                                    || !flag(record, "emailCodeValid")
                                    || !Crypto.same(
                                            emailCodeHash(hash, code),
                                            str(record, "emailCodeHash"))) {
                                db.audit(requestId(req), uid, null, null, "MFA_EMAIL", "DENIED");
                                return null;
                            }
                            db.update("delete from challenge where hash=?", hash);
                            db.audit(requestId(req), uid, null, null, "MFA_EMAIL", "SUCCESS");
                            return new Verified(session(uid), List.of());
                        });
        if (verified == null) throw invalid();
        return verified;
    }

    String setup(String raw) {
        String hash = Crypto.digest(raw);
        return db.write(
                () -> {
                    var record = challenge(hash);
                    if (record.get("mfaSecret") != null)
                        throw problem(409, "MFA_CONFIGURED", "MFA já está configurado.");
                    String purpose = "challenge:" + hash;
                    String saved = str(record, "pendingSeed");
                    String seed = saved == null ? Crypto.seed() : crypto.decrypt(purpose, saved);
                    if (saved == null)
                        db.update(
                                "update challenge set pending_seed=? where hash=?",
                                crypto.encrypt(purpose, seed),
                                hash);
                    return Crypto.uri(str(record, "email"), seed);
                });
    }

    Verified verify(HttpServletRequest req, String raw, String code, boolean enroll) {
        String hash = Crypto.digest(raw);
        security.rate("mfa:" + hash, 8);
        Verified result =
                db.write(
                        () -> {
                            var record = challenge(hash);
                            String uid = str(record, "userId");
                            String stored = str(record, enroll ? "pendingSeed" : "mfaSecret");
                            if (stored == null || (enroll && record.get("mfaSecret") != null))
                                throw invalid();
                            String seed =
                                    crypto.decrypt(
                                            enroll ? "challenge:" + hash : "mfa:" + uid, stored);
                            long step =
                                    Crypto.checkTotp(
                                            seed,
                                            code,
                                            ((Number) record.get("mfaStep")).longValue(),
                                            Instant.now());
                            boolean recovery =
                                    !enroll
                                            && Crypto.tokenFormat(code)
                                            && db.update(
                                                            "delete from recovery_code where"
                                                                    + " user_id=? and hash=?",
                                                            uid,
                                                            Crypto.digest(code))
                                                    == 1;
                            if (step < 0 && !recovery) {
                                db.audit(requestId(req), uid, null, null, "MFA", "DENIED");
                                return null;
                            }
                            List<String> codes = new ArrayList<>();
                            if (enroll) {
                                db.update(
                                        "update app_user set mfa_secret=?,mfa_step=? where id=?",
                                        crypto.encrypt("mfa:" + uid, seed),
                                        step,
                                        uid);
                                for (int i = 0; i < 8; i++) {
                                    String generated = Crypto.token();
                                    db.update(
                                            "insert into recovery_code(hash,user_id) values (?,?)",
                                            Crypto.digest(generated),
                                            uid);
                                    codes.add(generated);
                                }
                            } else if (!recovery) {
                                db.update("update app_user set mfa_step=? where id=?", step, uid);
                            }
                            db.update("delete from challenge where hash=?", hash);
                            db.audit(
                                    requestId(req),
                                    uid,
                                    null,
                                    null,
                                    recovery
                                            ? "MFA_RECOVERY_USED"
                                            : enroll ? "MFA_ENROLLED" : "LOGIN",
                                    "SUCCESS");
                            return new Verified(session(uid), List.copyOf(codes));
                        });
        if (result == null) throw invalid();
        return result;
    }

    Map<String, String> accept(
            HttpServletRequest req, String raw, String password, String rawEmail) {
        security.rate("invite-accept:" + req.getRemoteAddr(), 20);
        String hash = Crypto.digest(raw);
        if (invitation(hash) == null) throw invalid();
        String encoded = passwords.encode(password);
        return db.write(
                () -> {
                    var invite =
                            db.one(
                                    "select id,email,team_id,role::text from invitation where"
                                        + " hash=? and expires_at>now() and consumed_at is null and"
                                        + " revoked_at is null for update",
                                    hash);
                    if (invite == null
                            || (rawEmail != null && !email(rawEmail).equals(str(invite, "email"))))
                        throw invalid();
                    String uid;
                    String address = str(invite, "email");
                    String team = str(invite, "teamId");
                    var existing = db.one("select id from app_user where email=?", address);
                    if (existing != null) {
                        uid = str(existing, "id");
                        var actor = security.actor(req);
                        if (!uid.equals(actor.id())) throw invalid();
                        confirmPassword(actor, password);
                    } else {
                        uid = newId();
                        db.update(
                                "insert into app_user(id,email,password_hash) values (?,?,?)",
                                uid,
                                address,
                                encoded);
                    }
                    db.update(
                            "insert into membership(team_id,user_id,role) values (?,?,cast(? as"
                                    + " team_role))",
                            team,
                            uid,
                            str(invite, "role"));
                    db.update("update invitation set consumed_at=now() where hash=?", hash);
                    db.audit(
                            requestId(req),
                            uid,
                            team,
                            str(invite, "id"),
                            "INVITATION_ACCEPTED",
                            "SUCCESS");
                    return Map.of("id", uid, "email", address);
                });
    }

    private Map<String, Object> invitation(String hash) {
        return db.one(
                """
                select id,email,team_id,role::text from invitation where hash=?
                and expires_at>now() and consumed_at is null and revoked_at is null
                """,
                hash);
    }

    void reset(HttpServletRequest req, String raw, String password) {
        security.rate("reset-confirm:" + req.getRemoteAddr(), 20);
        String hash = Crypto.digest(raw);
        if (db.one("select hash from password_reset where hash=? and expires_at>now()", hash)
                == null) throw invalid();
        String encoded = passwords.encode(password);
        db.write(
                () -> {
                    var reset =
                            db.one(
                                    """
select r.user_id from password_reset r join app_user u on u.id=r.user_id
where r.hash=? and r.expires_at>now() and u.active
""",
                                    hash);
                    if (reset == null) throw invalid();
                    String uid = str(reset, "userId");
                    db.update("update app_user set password_hash=? where id=?", encoded, uid);
                    db.update("delete from password_reset where user_id=?", uid);
                    security.revokeUser(uid);
                    db.audit(requestId(req), uid, null, uid, "PASSWORD_RESET", "SUCCESS");
                    return null;
                });
    }

    void logout(HttpServletRequest req) {
        db.write(
                () -> {
                    var actor = security.actor(req);
                    db.update("delete from session where hash=?", req.getAttribute(SESSION_HASH));
                    db.audit(requestId(req), actor.id(), null, null, "LOGOUT", "SUCCESS");
                    return null;
                });
    }
}
