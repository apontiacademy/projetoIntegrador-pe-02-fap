package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;
import static br.com.teraploy.api.Db.*;
import static br.com.teraploy.api.SecuritySupport.requestId;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Service;

import java.util.*;

@Service
final class TeamsService {
    static final Set<String> OPERATIONAL =
            Set.of("project.write", "deploy.run", "deploy.rollback", "secrets.write", "logs.read");
    static final Set<String> RIGHTS =
            Set.of(
                    "project.write",
                    "deploy.run",
                    "deploy.rollback",
                    "secrets.write",
                    "logs.read",
                    "project.delete",
                    "audit.read");
    static final String USERS = "id,email,admin,active,created_at";
    static final String INVITATIONS =
            "id,email,team_id,role::text,expires_at,consumed_at,revoked_at,created_at";

    enum Role {
        DEVELOPER,
        VIEWER
    }

    final Db db;
    final SecuritySupport security;
    final Crypto crypto;

    TeamsService(Db db, SecuritySupport security, Crypto crypto) {
        this.db = db;
        this.security = security;
        this.crypto = crypto;
    }

    static void admin(Actor actor) {
        if (!actor.admin()) throw problem(403, "FORBIDDEN", "Acesso restrito à administração.");
    }

    static void denied() {
        throw problem(403, "FORBIDDEN", "Permissão insuficiente nesta equipe.");
    }

    static Set<String> effective(Map<String, Object> member) {
        if (member == null || "VIEWER".equals(member.get("role"))) return Set.of();
        var grants = new TreeSet<>(strings(member, "capabilities"));
        grants.retainAll(flag(member, "leader") ? RIGHTS : OPERATIONAL);
        return grants;
    }

    Map<String, Object> access(Actor actor, String team, String permission) {
        if (actor.admin()) {
            if (db.one("select id from team where id=?", team) == null) throw missing();
            return null;
        }
        var member = member(team, actor.id());
        if (member == null) throw missing();
        if (permission != null && !effective(member).contains(permission)) denied();
        return member;
    }

    Map<String, Object> member(String team, String user) {
        return db.one(
                """
select team_id,user_id,role::text,leader,capabilities,delegation from membership where team_id=? and user_id=?
""",
                team,
                user);
    }

    Map<String, Object> me(Actor actor) {
        var teams =
                db
                        .all(
                                """
select t.id,t.name,m.role::text,m.leader,m.capabilities,m.delegation
  from membership m join team t on t.id=m.team_id where m.user_id=? order by t.name
""",
                                actor.id())
                        .stream()
                        .map(
                                row -> {
                                    var caps = effective(row);
                                    var delegate = new TreeSet<String>();
                                    if (actor.admin()) delegate.addAll(OPERATIONAL);
                                    else if (flag(row, "leader")) {
                                        delegate.addAll(strings(row, "delegation"));
                                        delegate.retainAll(caps);
                                        delegate.retainAll(OPERATIONAL);
                                    }
                                    return Map.of(
                                            "id",
                                            str(row, "id"),
                                            "name",
                                            str(row, "name"),
                                            "role",
                                            str(row, "role"),
                                            "leader",
                                            flag(row, "leader"),
                                            "capabilities",
                                            caps,
                                            "canDelegate",
                                            delegate);
                                })
                        .toList();
        return Map.of(
                "user", actor, "capabilities", actor.admin() ? RIGHTS : Set.of(), "teams", teams);
    }

    Page<Map<String, Object>> list(Actor actor, Cursor cursor) {
        return page(
                db.all(
                        """
select t.id,t.name from team t
 where t.id>? and (? or exists(select 1 from membership m where m.team_id=t.id and m.user_id=?))
 order by t.id limit ?
""",
                        optional(cursor.id()),
                        actor.admin(),
                        actor.id(),
                        cursor.limit() + 1),
                cursor,
                row -> str(row, "id"));
    }

    Map<String, Object> create(HttpServletRequest req, String name) {
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    admin(actor);
                    String team = newId();
                    db.update("insert into team(id,name) values (?,?)", team, name);
                    db.audit(requestId(req), actor.id(), team, team, "TEAM_CREATED", "SUCCESS");
                    return Map.of("id", team, "name", name);
                });
    }

    Page<Map<String, Object>> members(Actor actor, String team, Cursor cursor) {
        access(actor, team, null);
        var rows =
                db
                        .all(
                                """
select m.team_id,m.user_id,m.role::text,m.leader,m.capabilities,m.delegation,
       u.id,u.email,u.admin,u.active,u.created_at
  from membership m join app_user u on u.id=m.user_id
 where m.team_id=? and m.user_id>? order by m.user_id limit ?
""",
                                team,
                                optional(cursor.id()),
                                cursor.limit() + 1)
                        .stream()
                        .map(
                                row -> {
                                    var copy = new LinkedHashMap<>(row);
                                    var user = new LinkedHashMap<String, Object>();
                                    for (String key :
                                            List.of("id", "email", "admin", "active", "createdAt"))
                                        user.put(key, copy.remove(key));
                                    copy.put("id", user.get("id"));
                                    copy.put("user", user);
                                    return (Map<String, Object>) copy;
                                })
                        .toList();
        return page(rows, cursor, row -> str(row, "id"));
    }

    Map<String, Object> changeMember(
            HttpServletRequest req, String team, String uid, Role role, List<String> raw) {
        Set<String> requested = grants(raw);
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    var initiator = access(actor, team, null);
                    var target = db.one("select admin,active from app_user where id=?", uid);
                    if (target == null || !flag(target, "active")) throw missing();
                    var before = member(team, uid);
                    boolean leader = before != null && flag(before, "leader");
                    if (!actor.admin()) {
                        if (initiator == null
                                || !flag(initiator, "leader")
                                || actor.id().equals(uid)
                                || flag(target, "admin")
                                || leader) denied();
                        var allowed = new HashSet<>(effective(initiator));
                        allowed.retainAll(strings(initiator, "delegation"));
                        allowed.retainAll(OPERATIONAL);
                        if (!allowed.containsAll(requested)
                                || !allowed.containsAll(effective(before))) {
                            throw problem(
                                    403,
                                    "DELEGATION_LIMIT",
                                    "A alteração ultrapassa o limite de delegação.");
                        }
                    }
                    if (leader && role != Role.DEVELOPER)
                        throw problem(
                                409,
                                "LEADER_DESIGNATION",
                                "Retire a designação de liderança primeiro.");
                    if (role == null) {
                        if (before == null) throw missing();
                        db.update(
                                "delete from membership where team_id=? and user_id=?", team, uid);
                        db.audit(
                                requestId(req), actor.id(), team, uid, "MEMBER_REMOVED", "SUCCESS");
                        return null;
                    }
                    if ((role == Role.VIEWER && !requested.isEmpty())
                            || (!leader && !OPERATIONAL.containsAll(requested))) {
                        throw problem(
                                400,
                                "INVALID_CAPABILITIES",
                                "Capacidades incompatíveis com o papel.");
                    }
                    db.update(
                            """
insert into membership(team_id,user_id,role,capabilities) values (?,?,cast(? as team_role),string_to_array(?,','))
on conflict(team_id,user_id) do update set role=excluded.role,capabilities=excluded.capabilities
""",
                            team,
                            uid,
                            role.name(),
                            String.join(",", requested));
                    db.audit(requestId(req), actor.id(), team, uid, "MEMBER_UPDATED", "SUCCESS");
                    return member(team, uid);
                });
    }

    Map<String, Object> designate(
            HttpServletRequest req, String team, String uid, boolean leader, List<String> raw) {
        Set<String> requested = grants(raw);
        if (!OPERATIONAL.containsAll(requested) || (!leader && !requested.isEmpty()))
            throw invalidInput();
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    admin(actor);
                    var membership = member(team, uid);
                    if (membership == null
                            || db.one("select id from app_user where id=? and active", uid) == null)
                        throw missing();
                    if (!"DEVELOPER".equals(membership.get("role")))
                        throw problem(409, "LEADER_ROLE", "A liderança requer vínculo Developer.");
                    var retained = new TreeSet<>(strings(membership, "capabilities"));
                    if (!leader) retained.retainAll(OPERATIONAL);
                    db.update(
                            """
update membership set leader=?,delegation=string_to_array(?,','),capabilities=string_to_array(?,',')
where team_id=? and user_id=?
""",
                            leader,
                            String.join(",", requested),
                            String.join(",", retained),
                            team,
                            uid);
                    if (flag(membership, "leader") != leader) security.revokeUser(uid);
                    db.audit(
                            requestId(req), actor.id(), team, uid, "LEADERSHIP_UPDATED", "SUCCESS");
                    return member(team, uid);
                });
    }

    Page<Map<String, Object>> users(Actor actor, Cursor cursor) {
        admin(actor);
        return page(
                db.all(
                        "select " + USERS + " from app_user where id>? order by id limit ?",
                        optional(cursor.id()),
                        cursor.limit() + 1),
                cursor,
                row -> str(row, "id"));
    }

    Map<String, Object> updateUser(
            HttpServletRequest req, String uid, Boolean admin, Boolean active) {
        if (admin == null && active == null) throw invalidInput();
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    admin(actor);
                    var user = db.one("select " + USERS + " from app_user where id=?", uid);
                    if (user == null) throw missing();
                    boolean oldAdmin = flag(user, "admin"), oldActive = flag(user, "active");
                    boolean nextAdmin = admin == null ? oldAdmin : admin;
                    boolean nextActive = active == null ? oldActive : active;
                    if (oldAdmin
                            && oldActive
                            && (!nextActive || !nextAdmin)
                            && db.one(
                                            "select id from app_user where admin and active and"
                                                    + " id<>? limit 1",
                                            uid)
                                    == null) {
                        throw problem(
                                409, "LAST_ADMIN", "Mantenha pelo menos um administrador ativo.");
                    }
                    db.update(
                            "update app_user set admin=?,active=? where id=?",
                            nextAdmin,
                            nextActive,
                            uid);
                    if (oldActive != nextActive || oldAdmin != nextAdmin) {
                        security.revokeUser(uid);
                        db.update("delete from password_reset where user_id=?", uid);
                    }
                    db.audit(requestId(req), actor.id(), null, uid, "USER_UPDATED", "SUCCESS");
                    return db.one("select " + USERS + " from app_user where id=?", uid);
                });
    }

    Map<String, Object> issueReset(HttpServletRequest req, String uid) {
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    admin(actor);
                    if (db.one("select id from app_user where id=? and active", uid) == null)
                        throw missing();
                    db.update("delete from password_reset where user_id=?", uid);
                    String raw = Crypto.token();
                    var expires =
                            db.one(
                                            """
insert into password_reset(hash,user_id,expires_at) values (?,?,now()+interval '20 minutes')
returning expires_at
""",
                                            Crypto.digest(raw),
                                            uid)
                                    .get("expiresAt");
                    db.audit(
                            requestId(req),
                            actor.id(),
                            null,
                            uid,
                            "PASSWORD_RESET_ISSUED",
                            "SUCCESS");
                    return Map.of("token", raw, "expiresAt", expires);
                });
    }

    Page<Map<String, Object>> invitations(Actor actor, Cursor cursor) {
        admin(actor);
        return page(
                db.all(
                        """
                        select %s from invitation
                        where cast(? as text) = '' or (created_at, id) < (
                            select created_at, id from invitation where id = ?
                        )
                        order by created_at desc, id desc limit ?
                        """.formatted(INVITATIONS),
                        optional(cursor.id()),
                        optional(cursor.id()),
                        cursor.limit() + 1),
                cursor,
                row -> str(row, "id"));
    }

    Map<String, Object> invite(HttpServletRequest req, String email, String team, Role role) {
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    admin(actor);
                    access(actor, team, null);
                    if (db.one(
                                    "select m.user_id from membership m join app_user u on"
                                            + " u.id=m.user_id where u.email=? and m.team_id=?",
                                    email,
                                    team)
                            != null) {
                        throw problem(409, "MEMBER_EXISTS", "Esta conta já pertence à equipe.");
                    }
                    db.update(
                            "update invitation set revoked_at=now() where email=? and team_id=? and"
                                    + " consumed_at is null and revoked_at is null",
                            email,
                            team);
                    String raw = Crypto.token(), id = newId();
                    var row =
                            db.one(
                                    """
insert into invitation(id,hash,email,team_id,role,expires_at)
values (?,?,?,?,cast(? as team_role),now()+interval '24 hours') returning
"""
                                            + INVITATIONS,
                                    id,
                                    Crypto.digest(raw),
                                    email,
                                    team,
                                    role.name());
                    row.put("token", raw);
                    row.put("link", crypto.origin + "/convite#token=" + raw);
                    db.audit(requestId(req), actor.id(), team, id, "INVITATION_ISSUED", "SUCCESS");
                    return row;
                });
    }

    void revokeInvite(HttpServletRequest req, String invitation) {
        db.write(
                () -> {
                    Actor actor = security.actor(req);
                    admin(actor);
                    var row =
                            db.one(
                                    "select team_id,consumed_at,revoked_at from invitation where"
                                            + " id=?",
                                    invitation);
                    if (row == null) throw missing();
                    if (row.get("consumedAt") != null)
                        throw problem(409, "INVITATION_USED", "O convite já foi utilizado.");
                    if (row.get("revokedAt") == null) {
                        db.update("update invitation set revoked_at=now() where id=?", invitation);
                        db.audit(
                                requestId(req),
                                actor.id(),
                                str(row, "teamId"),
                                invitation,
                                "INVITATION_REVOKED",
                                "SUCCESS");
                    }
                    return null;
                });
    }

    Page<Map<String, Object>> repositories(Actor actor, String team) {
        access(actor, team, "project.write");
        return new Page<>(
                db.all(
                        """
select r.id,r.full_name,r.workflow_file,
 array(select unnest(tr.branches) intersect select unnest(r.branches)) as branches from approved_repo r
 join team_repo tr on r.id=tr.repo_id where tr.team_id=? and tr.branches && r.branches order by r.full_name,r.id limit 100
""",
                        team),
                null);
    }

    Map<String, Object> approve(HttpServletRequest req, TeamsController.Repository input) {
        input.branches().forEach(ProjectsService::branch);
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    admin(actor);
                    var row =
                            db.one(
                                    """
insert into approved_repo(id,installation_id,full_name,workflow_file,branches,image)
values (?,?,?,?,string_to_array(?,','),?)
on conflict(id) do update set installation_id=excluded.installation_id,full_name=excluded.full_name,
    workflow_file=excluded.workflow_file,branches=excluded.branches,image=excluded.image
returning id,full_name,workflow_file,branches,image
""",
                                    input.repositoryId(),
                                    input.installationId(),
                                    input.fullName(),
                                    input.workflowFile(),
                                    String.join(",", input.branches()),
                                    input.image());
                    db.audit(
                            requestId(req),
                            actor.id(),
                            null,
                            input.repositoryId().toString(),
                            "REPO_APPROVED",
                            "SUCCESS");
                    return row;
                });
    }

    void link(HttpServletRequest req, String team, int repo, boolean enabled) {
        db.write(
                () -> {
                    Actor actor = security.actor(req);
                    admin(actor);
                    access(actor, team, null);
                    if (db.one("select id from approved_repo where id=?", repo) == null)
                        throw missing();
                    if (enabled)
                        db.update(
                                "insert into team_repo(team_id,repo_id,branches) select"
                                        + " ?,id,branches from approved_repo where id=? on"
                                        + " conflict(team_id,repo_id) do update set"
                                        + " branches=excluded.branches",
                                team,
                                repo);
                    else
                        db.update(
                                "delete from team_repo where team_id=? and repo_id=?", team, repo);
                    db.audit(
                            requestId(req),
                            actor.id(),
                            team,
                            Integer.toString(repo),
                            enabled ? "REPO_LINKED" : "REPO_UNLINKED",
                            "SUCCESS");
                    return null;
                });
    }

    Page<Map<String, Object>> audit(Actor actor, String team, Cursor cursor) {
        if (team == null) admin(actor);
        else access(actor, team, "audit.read");
        String scope = team == null ? "" : " and team_id=?";
        List<Object> args = new ArrayList<>();
        String query =
                "select e.*,(select id from operation where id=e.target_id) as deploy_id from"
                        + " audit_event e where true"
                        + scope;
        if (team != null) args.add(team);
        if (cursor.id() != null) {
            var anchor =
                    db.one(
                            "select id from audit_event where id=?" + scope,
                            team == null
                                    ? new Object[] {cursor.id()}
                                    : new Object[] {cursor.id(), team});
            if (anchor == null) throw missing();
            query += " and (created_at,id)<(select created_at,id from audit_event where id=?)";
            args.add(cursor.id());
        }
        args.add(cursor.limit() + 1);
        return page(
                db.all(query + " order by created_at desc,id desc limit ?", args.toArray()),
                cursor,
                row -> str(row, "id"));
    }

    static String optional(String value) {
        return value == null ? "" : value;
    }

    private static Set<String> grants(List<String> raw) {
        Set<String> result = raw == null ? Set.of() : new TreeSet<>(raw);
        if (!RIGHTS.containsAll(result)) throw invalidInput();
        return result;
    }
}
