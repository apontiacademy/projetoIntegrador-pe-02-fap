package br.com.teraploy.api;

import static br.com.teraploy.api.Db.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Supplier;

@Component
@ConditionalOnProperty(name = "teraploy.worker.enabled", havingValue = "true")
final class GitHubRuntime implements RuntimeAdapter {
    private final GitHubClient github;
    private final Db db;
    private final SshPublisher ssh;

    GitHubRuntime(GitHubClient github, Db db, SshPublisher ssh) {
        this.github = github;
        this.db = db;
        this.ssh = ssh;
    }

    public Evidence inspect(Request request) {
        return ssh.inspect(request);
    }

    public Evidence resume(
            Request request,
            Runnable authorize,
            Runnable renew,
            Supplier<Map<String, String>> env) {
        return execute(request, authorize, renew, env);
    }

    public Evidence execute(
            Request req, Runnable authorize, Runnable renew, Supplier<Map<String, String>> env) {
        String op = req.operationId();
        var state =
                db.one(
                        "select"
                            + " actor_id,run_id,expected_sha,workflow_id,phase,source_id,created_at<now()-interval"
                            + " '45 minutes' as expired from operation where id=?",
                        op);
        String phase = str(state, "phase");
        if ("PUBLISHING".equals(phase) || "HEALTHY".equals(phase)) return inspect(req);
        if (flag(state, "expired")) return new NoChange("BUILD_TIMEOUT");
        try {
            renew.run();
            authorize.run();
            if (req.type().equals("DELETE"))
                return publish(req, null, null, null, Map.of(), authorize, renew);
            String uid = str(state, "actorId");
            String token = github.token(uid);
            checkRepo(req, token);
            if (req.type().equals("ROLLBACK")) {
                var from =
                        db.one(
                                "select sha,tag from operation where id=? and project_id=? and"
                                        + " digest=?",
                                state.get("sourceId"),
                                req.projectId(),
                                req.sourceDigest());
                if (from == null) return new NoChange("INVALID_ROLLBACK_TARGET");
                return publish(
                        req,
                        str(from, "sha"),
                        req.sourceDigest(),
                        str(from, "tag"),
                        env.get(),
                        authorize,
                        renew);
            }
            String repo = "repos/" + req.repository().fullName() + "/";
            String runs = repo + "actions/runs/";
            if (phase == null) {
                var workflow =
                        github.workflow(token, req.repositoryId(), req.workflowFile())
                                .path("id")
                                .asLong();
                String sha =
                        github.get(token, repo + "branches/" + GitHubClient.encode(req.branch()))
                                .path("commit")
                                .path("sha")
                                .asText();
                if (!sha.matches("[a-f0-9]{40}")) return new NoChange("INVALID_REF");
                authorize.run();
                if (db.update(
                                "update operation set"
                                    + " expected_sha=?,workflow_id=?,phase='DISPATCHING' where id=?"
                                    + " and phase is null",
                                sha,
                                workflow,
                                op)
                        != 1) return new Unknown();
                JsonNode result =
                        github.api(
                                token,
                                repo + "actions/workflows/" + workflow + "/dispatches",
                                Map.of(
                                        "ref",
                                        req.branch(),
                                        "inputs",
                                        Map.of("deploy_id", op, "expected_sha", sha)));
                long run = result.path("workflow_run_id").asLong();
                if (run > 0) recordRun(op, run);
                return new Pending(5);
            }
            String sha = str(state, "expectedSha");
            long workflow = ((Number) state.get("workflowId")).longValue();
            if (state.get("runId") == null) {
                var list =
                        github.get(
                                token,
                                repo
                                        + "actions/workflows/"
                                        + workflow
                                        + "/runs?event=workflow_dispatch&head_sha="
                                        + sha
                                        + "&per_page=100");
                if (list.path("total_count").asInt() > 100) return new NoChange("AMBIGUOUS_RUN");
                List<Long> matches = new ArrayList<>();
                for (var run : list.path("workflow_runs"))
                    if (matches(req, run, sha, workflow)) matches.add(run.path("id").asLong());
                if (matches.size() > 1) return new NoChange("AMBIGUOUS_RUN");
                if (matches.isEmpty()) return new Unknown();
                recordRun(op, matches.getFirst());
                return new Pending(3);
            }
            long run = ((Number) state.get("runId")).longValue();
            var info = github.get(token, runs + run);
            if (!matches(req, info, sha, workflow) || info.path("id").asLong() != run)
                return new NoChange("RUN_MISMATCH");
            int attempt = info.path("run_attempt").asInt();
            if (attempt != 1) return new NoChange("ATTEMPT_MISMATCH");
            captureBuildProgress(op, token, runs + run, attempt, info);
            if (!info.path("status").asText().equals("completed")) return new Pending(8);
            if (!info.path("conclusion").asText().equals("success"))
                return new NoChange("BUILD_FAILED");
            String prefix = "teraploy-" + op + "-" + attempt + "-";
            var artifacts = github.get(token, runs + run + "/artifacts?per_page=100");
            List<String> digests = new ArrayList<>();
            for (var artifact : artifacts.path("artifacts")) {
                String name = artifact.path("name").asText();
                if (!artifact.path("expired").asBoolean() && name.startsWith(prefix))
                    digests.add(name.substring(prefix.length()));
            }
            if (artifacts.path("total_count").asInt() > 100
                    || digests.size() != 1
                    || !digests.getFirst().matches("[0-9a-f]{64}"))
                return new NoChange("INVALID_ARTIFACT");
            checkRepo(req, github.token(uid));
            return publish(
                    req,
                    sha,
                    "sha256:" + digests.getFirst(),
                    "run-" + run + "-" + attempt,
                    env.get(),
                    authorize,
                    renew);
        } catch (Api.Problem problem) {
            if (problem.status == 429) return new Pending(problem.retryAfter);
            if (problem.status >= 500) return new Unknown();
            return new NoChange(problem.code);
        }
    }

    static boolean matches(Request req, JsonNode run, String sha, long workflow) {
        return run.path("repository").path("id").asLong() == req.repositoryId()
                && run.path("workflow_id").asLong() == workflow
                && run.path("event").asText().equals("workflow_dispatch")
                && run.path("head_sha").asText().equals(sha)
                && run.path("head_branch").asText().equals(req.branch())
                && run.path("display_title").asText().equals("Teraploy " + req.operationId());
    }

    private void captureBuildProgress(
            String op, String token, String runPath, int attempt, JsonNode info) {
        JsonNode response;
        try {
            response = github.get(token, runPath + "/attempts/" + attempt + "/jobs?per_page=12");
        } catch (Api.Problem unavailable) {
            return;
        }
        if (response == null || !response.path("jobs").isArray()) return;
        var progress = JsonNodeFactory.instance.objectNode();
        buildItem(progress, info);
        var jobs = progress.putArray("jobs");
        var entries = response.path("jobs");
        boolean truncated = response.path("total_count").asInt() > 12 || entries.size() > 12;
        for (int i = 0; i < Math.min(entries.size(), 12); i++) {
            var entry = entries.get(i);
            var job = jobs.addObject();
            buildItem(job, entry);
            var steps = job.putArray("steps");
            var source = entry.path("steps");
            truncated |= source.size() > 40;
            for (int j = 0; j < Math.min(source.size(), 40); j++)
                buildItem(steps.addObject(), source.get(j));
        }
        progress.put("truncated", truncated);
        db.update(
                "update operation set build_progress=cast(? as jsonb) where id=? and phase='BUILDING'",
                progress.toString(),
                op);
    }

    private static void buildItem(ObjectNode target, JsonNode source) {
        for (String field : List.of("name", "status", "conclusion")) {
            String value = source.path(field).asText("");
            target.put(field, value.substring(0, Math.min(value.length(), 160)));
        }
    }

    private void checkRepo(Request req, String token) {
        github.checkWritableRepository(token, req.repositoryId(), req.repository().fullName());
    }

    void checkAccess(String actorId, int repositoryId, String fullName) {
        github.checkWritableRepository(github.token(actorId), repositoryId, fullName);
    }

    private void recordRun(String op, long run) {
        db.update(
                "update operation set run_id=?,run_attempt=1,phase='BUILDING' where id=? and run_id"
                        + " is null",
                run,
                op);
    }

    private Evidence publish(
            Request req,
            String sha,
            String digest,
            String tag,
            Map<String, String> env,
            Runnable authorize,
            Runnable renew) {
        renew.run();
        authorize.run();
        if (!req.type().equals("DELETE")
                && (sha == null
                        || !sha.matches("[0-9a-f]{40}")
                        || tag == null
                        || !tag.matches("run-[0-9]+-[0-9]+")))
            return new NoChange("INVALID_ARTIFACT");
        if (db.write(() -> db.update(
                        "update operation set"
                            + " phase='PUBLISHING',expected_sha=?,expected_digest=?,expected_tag=?"
                            + " where id=? and (phase is null or phase='BUILDING')",
                        sha,
                        digest,
                        tag,
                        req.operationId()))
                != 1) return new Unknown();
        return ssh.publish(req, sha, digest, tag, env);
    }
}
