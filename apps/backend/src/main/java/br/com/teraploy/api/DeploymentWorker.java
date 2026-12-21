package br.com.teraploy.api;

import static br.com.teraploy.api.Db.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Service;

import java.util.*;

@Service
final class DeploymentWorker {
    private final Db db;
    private final ProjectsService projects;
    private final Crypto crypto;
    private final ObjectMapper mapper;

    DeploymentWorker(Db db, ProjectsService projects, Crypto crypto, ObjectMapper mapper) {
        this.db = db;
        this.projects = projects;
        this.crypto = crypto;
        this.mapper = mapper;
    }

    boolean tick(RuntimeAdapter adapter) {
        String owner = Crypto.token();
        var operation = claim(owner);
        if (operation == null) return false;
        var snapshot = decode(str(operation, "config"));
        var input = toRequest(operation, snapshot);
        Runnable authorize = () -> authorize(operation, input, owner);
        Runnable renew = () -> renew(input.operationId(), owner);
        RuntimeAdapter.Evidence evidence;
        try {
            evidence =
                    dispatch(
                            adapter,
                            input,
                            snapshot,
                            authorize,
                            renew,
                            "RECONCILING".equals(operation.get("status")));
        } catch (AuthorizationRevoked denied) {
            evidence = new RuntimeAdapter.NoChange("AUTHORIZATION_REVOKED");
        } catch (RuntimeException failure) {
            evidence = new RuntimeAdapter.Unknown();
        }
        finish(operation, input, owner, evidence);
        return true;
    }

    private RuntimeAdapter.Evidence dispatch(
            RuntimeAdapter adapter,
            RuntimeAdapter.Request input,
            ProjectsService.Snapshot snapshot,
            Runnable authorize,
            Runnable renew,
            boolean recovering) {
        if (recovering)
            return adapter.resume(
                    input, authorize, renew, () -> environment(snapshot, input, authorize));
        try {
            authorize.run();
        } catch (AuthorizationRevoked failure) {
            return new RuntimeAdapter.NoChange("AUTHORIZATION_REVOKED");
        }
        return adapter.execute(
                input, authorize, renew, () -> environment(snapshot, input, authorize));
    }

    private Map<String, String> environment(
            ProjectsService.Snapshot snapshot, RuntimeAdapter.Request input, Runnable authorize) {
        authorize.run();
        var values = new LinkedHashMap<String, String>();
        snapshot.env()
                .forEach(
                        entry -> {
                            String key = str(entry, "key");
                            values.put(
                                    key,
                                    crypto.decrypt(
                                            ProjectsService.aad(
                                                    input.projectId(), key, num(entry, "revision")),
                                            str(entry, "ciphertext")));
                        });
        return Map.copyOf(values);
    }

    private Map<String, Object> claim(String owner) {
        return db.tx(
                () -> {
                    var job =
                            db.one(
                                    """
select j.operation_id from job j join operation o on o.id=j.operation_id
where j.available_at<=now() and (j.lease_until is null or j.lease_until<=now())
  and o.status in ('QUEUED','RUNNING','RECONCILING')
order by j.available_at,j.operation_id for update of j skip locked limit 1
""");
                    if (job == null) return null;
                    String op = str(job, "operationId");
                    db.update(
                            "update job set worker_id=?,lease_until=now()+interval '2"
                                    + " minutes',attempts=attempts+1 where operation_id=?",
                            owner,
                            op);
                    return db.one(
                            """
update operation set status=case when status='QUEUED' or phase='BUILDING' then 'RUNNING'::operation_status else 'RECONCILING'::operation_status end,
    updated_at=now() where id=? returning id,project_id,actor_id,type::text,status::text,config::text
""",
                            op);
                });
    }

    private void renew(String operationId, String owner) {
        if (db.update(
                        """
                        update job set lease_until=now()+interval '2 minutes'
                        where operation_id=? and worker_id=? and lease_until>now()
                        """,
                        operationId,
                        owner)
                != 1) {
            throw new IllegalStateException("Lease expirado.");
        }
    }

    private void authorize(
            Map<String, Object> operation, RuntimeAdapter.Request request, String owner) {
        db.write(
                () -> {
                    if (db.one(
                                    "select operation_id from job where operation_id=? and"
                                            + " worker_id=? and lease_until>now()",
                                    request.operationId(),
                                    owner)
                            == null) {
                        throw new IllegalStateException("Lease expirado.");
                    }
                    var project =
                            db.one(
                                    "select team_id from project where id=? and deleted_at is null",
                                    request.projectId());
                    var actor =
                            db.one(
                                    "select id,admin from app_user where id=? and active",
                                    str(operation, "actorId"));
                    if (project == null || actor == null) throw new AuthorizationRevoked();
                    String team = str(project, "teamId");
                    if (!flag(actor, "admin")) {
                        var member =
                                db.one(
                                        "select role::text,leader,capabilities from membership"
                                                + " where team_id=? and user_id=?",
                                        team,
                                        str(actor, "id"));
                        if (!TeamsService.effective(member)
                                .contains(ProjectsService.Type.valueOf(request.type()).right))
                            throw new AuthorizationRevoked();
                    }
                    if (!request.type().equals("DELETE")) {
                        Map<String, Object> approval;
                        try {
                            approval =
                                    projects.approved(
                                            team,
                                            request.repositoryId(),
                                            request.branch(),
                                            request.workflowFile());
                        } catch (Api.Problem failure) {
                            throw new AuthorizationRevoked();
                        }
                        var current = repository(approval);
                        if (!current.equals(request.repository())) throw new AuthorizationRevoked();
                    }
                    return null;
                });
    }

    private void finish(
            Map<String, Object> operation,
            RuntimeAdapter.Request request,
            String owner,
            RuntimeAdapter.Evidence evidence) {
        if (evidence instanceof RuntimeAdapter.Pending pending) {
            db.update(
                    "update job set worker_id=null,lease_until=null,available_at=now()+? * interval"
                        + " '1 second' where operation_id=? and worker_id=? and lease_until>now()",
                    pending.seconds(),
                    request.operationId(),
                    owner);
            return;
        }
        RuntimeAdapter.Published publication =
                evidence instanceof RuntimeAdapter.Published published && valid(request, published)
                        ? published
                        : null;
        boolean removed =
                evidence instanceof RuntimeAdapter.Removed && "DELETE".equals(request.type());
        String status =
                publication != null || removed
                        ? "SUCCEEDED"
                        : evidence instanceof RuntimeAdapter.NoChange || evidence instanceof RuntimeAdapter.Stopped
                                ? "FAILED" : "RECONCILING";
        String op = request.operationId(), pid = request.projectId();
        db.write(
                () -> {
                    if (db.update(
                                    """
update job set worker_id=null,lease_until=null,available_at=now()+interval '1 minute'
where operation_id=? and worker_id=? and lease_until>now()
""",
                                    op,
                                    owner)
                            != 1) return null;
                    if (publication != null || removed || evidence instanceof RuntimeAdapter.Stopped)
                        db.update(
                                "update operation set active=false,updated_at=now() where"
                                        + " project_id=? and active",
                                pid);
                    if (removed) {
                        db.update("delete from env_variable where project_id=?", pid);
                        db.update(
                                "update operation set config=config-'env' where project_id=?", pid);
                        db.update(
                                "update project set external_port=null,deleted_at=now() where id=?",
                                pid);
                    }
                    String error =
                            evidence instanceof RuntimeAdapter.NoChange noChange
                                    ? code(noChange.code(), "[A-Z0-9_]{1,48}", "EXECUTION_FAILED")
                                    : evidence instanceof RuntimeAdapter.Stopped ? "VPS_STOPPED" : null;
                    db.update(
                            """
update operation set status=cast(? as operation_status),active=?,digest=?,sha=?,tag=?,error_code=?,updated_at=now() where id=?
""",
                            status,
                            publication != null,
                            publication == null ? null : publication.digest(),
                            publication == null ? null : publication.sha(),
                            publication == null
                                    ? null
                                    : code(
                                            publication.tag(),
                                            "[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}",
                                            null),
                            error,
                            op);
                    var project = db.one("select team_id from project where id=?", pid);
                    var origin =
                            db.one(
                                    "select request_id from audit_event where target_id=? and"
                                            + " action=? order by created_at limit 1",
                                    op,
                                    request.type() + "_REQUESTED");
                    db.audit(
                            origin == null ? op : str(origin, "requestId"),
                            str(operation, "actorId"),
                            str(project, "teamId"),
                            op,
                            request.type() + "_WORKER",
                            status);
                    return null;
                });
    }

    private static boolean valid(
            RuntimeAdapter.Request request, RuntimeAdapter.Published evidence) {
        return !"DELETE".equals(request.type())
                && code(evidence.digest(), "sha256:[a-f0-9]{64}", null) != null
                && code(evidence.sha(), "[a-f0-9]{40}", null) != null
                && (!"ROLLBACK".equals(request.type())
                        || evidence.digest().equals(request.sourceDigest()));
    }

    private static String code(String value, String pattern, String fallback) {
        return value != null && value.matches(pattern) ? value : fallback;
    }

    private ProjectsService.Snapshot decode(String data) {
        try {
            return mapper.readValue(data, ProjectsService.Snapshot.class);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Snapshot inválido.", failure);
        }
    }

    private static RuntimeAdapter.Request toRequest(
            Map<String, Object> operation, ProjectsService.Snapshot snapshot) {
        return new RuntimeAdapter.Request(
                str(operation, "id"),
                str(operation, "projectId"),
                str(operation, "type"),
                snapshot.configRevision(),
                snapshot.repositoryId(),
                snapshot.workflowFile(),
                snapshot.branch(),
                snapshot.internalPort(),
                snapshot.externalPort(),
                snapshot.healthPath(),
                snapshot.sourceDigest(),
                repository(snapshot.repo()));
    }

    private static RuntimeAdapter.Repository repository(Map<String, Object> row) {
        return row == null
                ? null
                : new RuntimeAdapter.Repository(
                        str(row, "installationId"), str(row, "fullName"), str(row, "image"));
    }

    private static final class AuthorizationRevoked extends RuntimeException {}
}
