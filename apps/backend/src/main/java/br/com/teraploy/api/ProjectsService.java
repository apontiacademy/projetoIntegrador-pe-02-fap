package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;
import static br.com.teraploy.api.Db.*;
import static br.com.teraploy.api.SecuritySupport.requestId;
import static br.com.teraploy.api.TeamsService.optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

@Service
final class ProjectsService {
    static final String WORKFLOW = "[a-zA-Z0-9][a-zA-Z0-9._-]{0,95}\\.ya?ml";
    static final String HEALTH = "/(?:[a-zA-Z0-9_-]+/)*[a-zA-Z0-9_-]*";
    static final String ENV_KEY = "[A-Z_][A-Z0-9_]{0,63}";
    static final String OPERATIONS =
            "id,project_id,actor_id,type::text,operation_number,status::text,source_id,sha,digest,tag,run_id,run_attempt,expected_sha,phase,health_url,container_id,active,error_code,created_at,updated_at";
    private static final String OPERATION_DETAILS =
            OPERATIONS + ",build_progress::text as build_progress,"
                    + " (select coalesce(nullif(trim(u.display_name),''),u.email)"
                    + " from app_user u where u.id=operation.actor_id) as actor_name,"
                    + " (config->>'internalPort')::integer as internal_port,"
                    + " config->>'healthPath' as health_path";

    enum Type {
        DEPLOY("deploy.run"),
        ROLLBACK("deploy.rollback"),
        DELETE("project.delete");
        final String right;

        Type(String right) {
            this.right = right;
        }
    }

    enum Status {
        QUEUED,
        RUNNING,
        RECONCILING,
        SUCCEEDED,
        FAILED
    }

    record Accepted(String id, String status, String statusUrl) {}

    record Created(String id, int configRevision) {}

    record Scoped(Map<String, Object> project, Set<String> capabilities) {}

    record Environment(int revision, List<Map<String, Object>> items) {}

    record Replay(String actor, String scope, String key, String fingerprint) {}

    record Snapshot(
            int configRevision,
            String branch,
            int internalPort,
            String healthPath,
            Integer externalPort,
            int repositoryId,
            String workflowFile,
            String sourceDigest,
            Map<String, Object> repo,
            List<Map<String, Object>> env) {}

    private final Db db;
    private final Crypto crypto;
    private final TeamsService teams;
    private final SecuritySupport security;
    private final ObjectMapper mapper;
    private final ObjectProvider<SshPublisher> executor;
    private final ObjectProvider<GitHubRuntime> githubRuntime;

    private record PublicationAccess(String actorId, int repositoryId, String fullName) {}

    ProjectsService(
            Db db,
            Crypto crypto,
            TeamsService teams,
            SecuritySupport security,
            ObjectMapper mapper,
            ObjectProvider<SshPublisher> executor,
            ObjectProvider<GitHubRuntime> githubRuntime) {
        this.db = db;
        this.crypto = crypto;
        this.teams = teams;
        this.security = security;
        this.mapper = mapper;
        this.executor = executor;
        this.githubRuntime = githubRuntime;
    }

    static String branch(String value) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9._/-]{0,127}")
                || value.contains("..")
                || Arrays.stream(value.split("/", -1))
                        .anyMatch(
                                part ->
                                        part.isEmpty()
                                                || part.startsWith(".")
                                                || part.endsWith(".")
                                                || part.endsWith(".lock"))) {
            throw invalidInput();
        }
        return value;
    }

    static String name(String raw) {
        String value = raw.strip();
        if (value.length() < 2 || value.length() > 100) throw invalidInput();
        return value;
    }

    private static String envKey(String value) {
        if (!value.matches(ENV_KEY)) throw invalidInput();
        return value;
    }

    private static String envValue(String value) {
        if (value.indexOf(0) >= 0 || value.contains("\n") || value.contains("\r"))
            throw invalidInput();
        return value;
    }

    static String etag(int revision) {
        return "\"" + revision + "\"";
    }

    private static void match(HttpServletRequest req, Map<String, Object> project) {
        String header = req.getHeader(HttpHeaders.IF_MATCH);
        if (header == null) throw problem(428, "REVISION_REQUIRED", "Envie o cabeçalho If-Match.");
        if (!etag(num(project, "configRevision")).equals(header)) {
            throw problem(412, "STALE_REVISION", "Atualize o projeto e tente novamente.");
        }
    }

    private Scoped project(Actor actor, String id, String right, boolean allowDeleted) {
        var row =
                db.one(
                        "select p.*,(select full_name from approved_repo where id=p.repository_id)"
                                + " as full_name from project p where p.id=?",
                        id);
        if (row == null || (!allowDeleted && row.get("deletedAt") != null)) throw missing();
        var membership = teams.access(actor, str(row, "teamId"), right);
        return new Scoped(
                row, actor.admin() ? TeamsService.RIGHTS : TeamsService.effective(membership));
    }

    Map<String, Object> approved(String team, int repo, String branch, String workflow) {
        var row =
                db.one(
                        """
select r.id,r.installation_id,r.full_name,r.workflow_file,
 array(select unnest(tr.branches) intersect select unnest(r.branches)) as branches,r.image from approved_repo r
  join team_repo tr on tr.repo_id=r.id where tr.team_id=? and r.id=?
""",
                        team,
                        repo);
        if (row == null
                || !workflow.equals(str(row, "workflowFile"))
                || !strings(row, "branches").contains(branch)) {
            throw problem(
                    409,
                    "REPO_NOT_APPROVED",
                    "Repositório, branch ou workflow sem aprovação para esta equipe.");
        }
        return row;
    }

    Page<Map<String, Object>> list(
            HttpServletRequest req, String team, String search, Status status, Cursor cursor) {
        Actor actor = security.actor(req);
        if (team != null) teams.access(actor, team, null);
        if (search != null && search.length() > 100) throw invalidInput();
        List<Object> args =
                new ArrayList<>(List.of(optional(cursor.id()), actor.admin(), actor.id()));
        String query =
                """
select p.*,(select full_name from approved_repo where id=p.repository_id) as full_name,
 (select sha from operation where project_id=p.id and active) as active_sha from project p where p.id>? and p.deleted_at is null
  and (? or exists(select 1 from membership m where m.team_id=p.team_id and m.user_id=?))
""";
        if (team != null) {
            query += " and p.team_id=?";
            args.add(team);
        }
        if (search != null && !search.isBlank()) {
            query += " and position(lower(?) in lower(p.name))>0";
            args.add(search.strip());
        }
        if (status != null) {
            query +=
                    " and (select o.status from operation o where o.project_id=p.id order by"
                            + " o.created_at desc,o.id desc limit 1)=cast(? as operation_status)";
            args.add(status.name());
        }
        args.add(cursor.limit() + 1);
        var rows = db.all(query + " order by p.id limit ?", args.toArray());
        List<String> ids = rows.stream().map(row -> str(row, "id")).toList();
        Map<String, Map<String, Object>> latest = new HashMap<>();
        if (!ids.isEmpty()) {
            db.all(
                            "select distinct on(project_id) "
                                    + OPERATIONS
                                    + " "
                                    + """
                                    from operation where project_id=any(string_to_array(?,','))
                                    order by project_id,created_at desc,id desc
                                    """,
                            String.join(",", ids))
                    .forEach(row -> latest.put(str(row, "projectId"), row));
        }
        rows.forEach(row -> row.put("latestOperation", latest.get(str(row, "id"))));
        return page(rows, cursor, row -> str(row, "id"));
    }

    Created create(HttpServletRequest req, ProjectsController.Create input) {
        String team = id(input.teamId()),
                name = name(input.name()),
                branch = branch(input.branch());
        var environment = new TreeMap<String, String>();
        if (input.initialEnv() != null) {
            for (var entry : input.initialEnv()) {
                if (environment.put(envKey(entry.key()), envValue(entry.value())) != null)
                    throw invalidInput();
            }
        }
        var fingerprint =
                List.of(
                        team,
                        name,
                        branch,
                        input.repositoryId(),
                        input.workflowFile(),
                        input.internalPort(),
                        input.healthPath(),
                        environment);
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    teams.access(actor, team, "project.write");
                    Replay replay = replay(req, actor, "project:create", fingerprint);
                    String previous = prior(replay);
                    if (previous != null) return new Created(previous, 1);
                    approved(team, input.repositoryId(), branch, input.workflowFile());
                    var port =
                            db.one(
                                    """
select port from generate_series(4000,4020) port
 where not exists(select 1 from project p where p.external_port=port)
 order by port limit 1
""");
                    if (port == null)
                        throw problem(
                                409,
                                "NO_PORT_AVAILABLE",
                                "Todas as portas do laboratório estão reservadas.");
                    String pid = newId();
                    db.update(
                            """
insert into project(id,team_id,repository_id,name,branch,workflow_file,internal_port,external_port,health_path)
values (?,?,?,?,?,?,?,?,?)
""",
                            pid,
                            team,
                            input.repositoryId(),
                            name,
                            branch,
                            input.workflowFile(),
                            input.internalPort(),
                            num(port, "port"),
                            input.healthPath());
                    environment.forEach((key, value) -> storeEnv(pid, key, value, 1));
                    save(replay, pid);
                    db.audit(requestId(req), actor.id(), team, pid, "PROJECT_CREATED", "SUCCESS");
                    return new Created(pid, 1);
                });
    }

    Map<String, Object> details(HttpServletRequest req, String pid) {
        return db.read(
                () -> {
                    var scoped = project(security.actor(req), pid, null, false);
                    var row = scoped.project();
                    var current =
                            db.one(
                                    "select "
                                            + OPERATION_DETAILS
                                            + " from operation where project_id=? and active",
                                    pid);
                    row.put("capabilities", scoped.capabilities());
                    row.put("activeDeployment", withBuildProgress(current));
                    row.put("runtime", current == null ? "INACTIVE" : "ACTIVE");
                    row.put(
                            "latestOperation",
                            withBuildProgress(db.one(
                                    "select "
                                            + OPERATION_DETAILS
                                            + " from operation where project_id=? order by"
                                            + " created_at desc,id desc limit 1",
                                    pid)));
                    return row;
                });
    }

    Map<String, Object> patch(HttpServletRequest req, String pid, ProjectsController.Patch input) {
        String name = input.name() == null ? null : name(input.name()),
                branch = input.branch() == null ? null : branch(input.branch());
        if (name == null
                && branch == null
                && input.internalPort() == null
                && input.healthPath() == null) throw invalidInput();
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    var row = project(actor, pid, "project.write", false).project();
                    match(req, row);
                    String team = str(row, "teamId");
                    if (branch != null)
                        approved(team, num(row, "repositoryId"), branch, str(row, "workflowFile"));
                    var result =
                            db.one(
                                    """
update project set name=coalesce(?,name),branch=coalesce(?,branch),
       internal_port=coalesce(?,internal_port),health_path=coalesce(?,health_path),config_revision=config_revision+1
where id=? returning *
""",
                                    name,
                                    branch,
                                    input.internalPort(),
                                    input.healthPath(),
                                    pid);
                    db.audit(requestId(req), actor.id(), team, pid, "PROJECT_UPDATED", "SUCCESS");
                    return result;
                });
    }

    Environment env(HttpServletRequest req, String pid) {
        return db.read(
                () -> {
                    var row = project(security.actor(req), pid, "secrets.write", false).project();
                    return new Environment(
                            num(row, "configRevision"),
                            db.all(
                                    "select key,updated_at from env_variable where project_id=?"
                                            + " order by key",
                                    pid));
                });
    }

    int changeEnv(HttpServletRequest req, String pid, String key, String value) {
        envKey(key);
        if (value != null) envValue(value);
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    var row = project(actor, pid, "secrets.write", false).project();
                    match(req, row);
                    if (db.one("""
                            select id from operation where project_id=? and phase='PUBLISHING'
                            and status in ('RUNNING','RECONCILING') limit 1
                            """, pid) != null)
                        throw problem(409, "OPERATION_ACTIVE", "Aguarde a confirmação da publicação para alterar as variáveis.");
                    int revision = num(row, "configRevision") + 1;
                    if (value == null) {
                        if (db.update(
                                        "delete from env_variable where project_id=? and key=?",
                                        pid,
                                        key)
                                == 0) throw missing();
                    } else {
                        if (db.one(
                                                "select key from env_variable where project_id=?"
                                                        + " and key=?",
                                                pid,
                                                key)
                                        == null
                                && num(
                                                db.one(
                                                        "select count(*) as total from env_variable"
                                                                + " where project_id=?",
                                                        pid),
                                                "total")
                                        >= 40) {
                            throw problem(
                                    409, "ENV_LIMIT", "O projeto atingiu o limite de variáveis.");
                        }
                        storeEnv(pid, key, value, revision);
                    }
                    db.update("update project set config_revision=? where id=?", revision, pid);
                    db.audit(
                            requestId(req),
                            actor.id(),
                            str(row, "teamId"),
                            pid,
                            value == null ? "ENV_REMOVED" : "ENV_UPDATED",
                            "SUCCESS");
                    return revision;
                });
    }

    static String aad(String pid, String key, int revision) {
        return "env:" + pid + ":" + key + ":" + revision;
    }

    private void storeEnv(String pid, String key, String value, int revision) {
        db.update(
                """
insert into env_variable(project_id,key,ciphertext,revision,updated_at) values (?,?,?,?,now())
on conflict(project_id,key) do update set ciphertext=excluded.ciphertext,revision=excluded.revision,updated_at=now()
""",
                pid,
                key,
                crypto.encrypt(aad(pid, key, revision), value),
                revision);
    }

    Accepted enqueue(HttpServletRequest req, String pid, Type type, String sourceId) {
        var runtime = type == Type.DELETE ? null : githubRuntime.getIfAvailable();
        if (runtime != null) {
            var access = db.read(() -> publicationAccess(req, pid, type, sourceId));
            if (access != null)
                runtime.checkAccess(access.actorId(), access.repositoryId(), access.fullName());
        }
        return db.write(
                () -> {
                    Actor actor = security.actor(req);
                    var row = project(actor, pid, type.right, type == Type.DELETE).project();
                    Replay replay =
                            replay(req, actor, "project:" + pid + ":" + type, optional(sourceId));
                    String before = prior(replay);
                    if (before != null)
                        return accepted(
                                before,
                                str(
                                        db.one(
                                                "select status::text from operation where id=?",
                                                before),
                                        "status"),
                                pid);
                    if (row.get("deletedAt") != null) throw missing();
                    if (type != Type.DEPLOY) match(req, row);
                    if (operationActive(pid)) throw operationInProgress();
                    String targetBranch = str(row, "branch"),
                            path = str(row, "healthPath"),
                            sourceDigest = null;
                    int internalPort = num(row, "internalPort");
                    if (sourceId != null) {
                        var source = rollbackSource(pid, sourceId);
                        sourceDigest = str(source, "digest");
                        JsonNode historic = tree(str(source, "config"));
                        targetBranch = historic.get("branch").asText();
                        path = historic.get("healthPath").asText();
                        internalPort = historic.get("internalPort").asInt();
                    }
                    String team = str(row, "teamId"), workflow = str(row, "workflowFile");
                    int repo = num(row, "repositoryId");
                    var approval =
                            type == Type.DELETE
                                    ? null
                                    : approved(team, repo, targetBranch, workflow);
                    var environment =
                            type == Type.DELETE
                                    ? List.<Map<String, Object>>of()
                                    : db.all(
                                            """
select key,ciphertext,revision from env_variable where project_id=? order by key
""",
                                            pid);
                    var config =
                            new Snapshot(
                                    num(row, "configRevision"),
                                    targetBranch,
                                    internalPort,
                                    path,
                                    (Integer) row.get("externalPort"),
                                    repo,
                                    workflow,
                                    sourceDigest,
                                    approval,
                                    environment);
                    String op = newId();
                    db.update(
                            """
insert into operation(id,project_id,actor_id,type,source_id,config,updated_at,operation_number)
values (?,?,?,cast(? as operation_type),?,cast(? as jsonb),now(),
        (select coalesce(max(operation_number),0)+1
         from operation where project_id=? and type=cast(? as operation_type)))
""",
                            op,
                            pid,
                            actor.id(),
                            type.name(),
                            sourceId,
                            json(config),
                            pid,
                            type.name());
                    db.update("insert into job(operation_id) values (?)", op);
                    save(replay, op);
                    db.audit(
                            requestId(req),
                            actor.id(),
                            team,
                            op,
                            type.name() + "_REQUESTED",
                            "SUCCESS");
                    return accepted(op, "QUEUED", pid);
                });
    }

    private PublicationAccess publicationAccess(HttpServletRequest req, String pid, Type type, String sourceId) {
        Actor actor = security.actor(req);
        var row = project(actor, pid, type.right, false).project();
        var replay = replay(req, actor, "project:" + pid + ":" + type, optional(sourceId));
        if (prior(replay) != null) return null;
        if (type == Type.ROLLBACK) match(req, row);
        if (operationActive(pid)) throw operationInProgress();
        String branch = sourceId == null ? str(row, "branch")
                : tree(str(rollbackSource(pid, sourceId), "config")).path("branch").asText();
        int repositoryId = num(row, "repositoryId");
        var approval = approved(str(row, "teamId"), repositoryId, branch, str(row, "workflowFile"));
        return new PublicationAccess(actor.id(), repositoryId, str(approval, "fullName"));
    }

    private boolean operationActive(String pid) {
        return db.one("select id from operation where project_id=? and status in"
                + " ('QUEUED','RUNNING','RECONCILING')", pid) != null;
    }

    private static Problem operationInProgress() {
        return problem(409, "OPERATION_ACTIVE", "Já existe uma operação em andamento para este projeto.");
    }

    private Map<String, Object> rollbackSource(String pid, String sourceId) {
        var source = db.one("""
                select status::text,digest,config::text from operation
                where id=? and project_id=? and type<>'DELETE'
                """, sourceId, pid);
        if (source == null) throw missing();
        String digest = str(source, "digest");
        if (!"SUCCEEDED".equals(source.get("status")) || digest == null || !digest.matches("sha256:[a-f0-9]{64}"))
            throw problem(409, "INVALID_ROLLBACK_TARGET", "Escolha uma versão publicada com sucesso.");
        return source;
    }

    private Replay replay(HttpServletRequest req, Actor actor, String scope, Object input) {
        String key = req.getHeader("Idempotency-Key");
        if (key == null || !key.matches("[a-zA-Z0-9_:-]{8,128}")) throw invalidInput();
        return new Replay(actor.id(), scope, key, crypto.sign("idempotency", json(input)));
    }

    private String prior(Replay request) {
        var row =
                db.one(
                        "select fingerprint,resource_id from idempotency where actor_id=? and"
                                + " scope=? and key=?",
                        request.actor(),
                        request.scope(),
                        request.key());
        if (row == null) return null;
        if (!Crypto.same(request.fingerprint(), str(row, "fingerprint"))) {
            throw problem(
                    409, "IDEMPOTENCY_MISMATCH", "A chave já foi usada com dados diferentes.");
        }
        return str(row, "resourceId");
    }

    private void save(Replay request, String resource) {
        db.update(
                "insert into idempotency(actor_id,scope,key,fingerprint,resource_id) values"
                        + " (?,?,?,?,?)",
                request.actor(),
                request.scope(),
                request.key(),
                request.fingerprint(),
                resource);
    }

    static Accepted accepted(String id, String status, String pid) {
        return new Accepted(id, status, PREFIX + "/projects/" + pid + "/operations/" + id);
    }

    Page<Map<String, Object>> history(HttpServletRequest req, String pid, Cursor cursor) {
        project(security.actor(req), pid, null, false);
        String sql =
                "select " + OPERATION_DETAILS + " from operation where project_id=? and type<>'DELETE'";
        List<Object> args = new ArrayList<>();
        args.add(pid);
        if (cursor.id() != null) {
            if (db.one(
                            "select id from operation where project_id=? and id=? and"
                                    + " type<>'DELETE'",
                            pid,
                            cursor.id())
                    == null) throw missing();
            sql += " and (created_at,id)<(select created_at,id from operation where id=?)";
            args.add(cursor.id());
        }
        args.add(cursor.limit() + 1);
        return page(
                db.all(sql + " order by created_at desc,id desc limit ?", args.toArray())
                        .stream().map(this::withBuildProgress).toList(),
                cursor,
                row -> str(row, "id"));
    }

    Map<String, Object> operation(
            HttpServletRequest req, String pid, String op, boolean deployment) {
        project(security.actor(req), pid, null, !deployment);
        var row =
                db.one(
                        "select "
                                + OPERATION_DETAILS
                                + " from operation where project_id=? and id=?"
                                + (deployment ? " and type<>'DELETE'" : ""),
                        pid,
                        op);
        if (row == null) throw missing();
        return withBuildProgress(row);
    }

    private Map<String, Object> withBuildProgress(Map<String, Object> row) {
        if (row != null && row.get("buildProgress") instanceof String progress)
            row.put("buildProgress", tree(progress));
        return row;
    }

    Object logs(HttpServletRequest req, String pid, int tail) {
        if (!Set.of(100, 200, 500).contains(tail)) throw invalidInput();
        project(security.actor(req), pid, "logs.read", false);
        var active = db.one("""
                select id,container_id, array(
                    select entry->>'key' from jsonb_array_elements(config->'env') entry
                ) as env_keys from operation where project_id=? and active
                """, pid);
        if (active != null) {
            var ssh = executor.getIfAvailable();
            String container = str(active, "containerId");
            String operation = str(active, "id");
            var logs = ssh == null || container == null ? null
                    : ssh.logs(pid, operation, container, tail, strings(active, "envKeys"));
            if (logs == null || db.one("select id from operation where id=? and active", operation) == null)
                throw problem(503, "EXECUTOR_UNAVAILABLE", "Não foi possível consultar os logs da versão ativa.");
            return Map.of("text", logs.text(), "truncated", logs.truncated(), "fetchedAt", Instant.now(),
                    "runtime", logs.stopped() ? "INACTIVE" : "ACTIVE");
        }
        return Map.of(
                "text",
                "Nenhum container ativo para este projeto.",
                "truncated",
                false,
                "fetchedAt",
                Instant.now(),
                "runtime",
                "INACTIVE");
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Não foi possível serializar o registro.", error);
        }
    }

    private JsonNode tree(String value) {
        try {
            return mapper.readTree(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Configuração persistida inválida.", error);
        }
    }
}
