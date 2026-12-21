package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;
import static br.com.teraploy.api.Db.*;
import static br.com.teraploy.api.SecuritySupport.requestId;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping(Api.PREFIX + "/github")
class CatalogController {
    private final GitHubClient github;
    private final Db db;
    private final TeamsService teams;
    private final SecuritySupport security;

    CatalogController(GitHubClient github, Db db, TeamsService teams, SecuritySupport security) {
        this.github = github;
        this.db = db;
        this.teams = teams;
        this.security = security;
    }

    @GetMapping("/catalog")
    Object catalog(HttpServletRequest req, @RequestParam(defaultValue = "1") int page) {
        if (page < 1) throw invalidInput();
        var uid = security.actor(req).id();
        String token = github.token(uid);
        var account = db.one("select github_id from github_account where user_id=?", uid);
        List<Object> items = new ArrayList<>();
        for (JsonNode row :
                github.get(
                        token,
                        "user/repos?per_page=50&sort=full_name&affiliation=owner,collaborator,organization_member&page="
                                + page)) {
            var owner = row.path("owner");
            String category =
                    owner.path("type").asText().equals("Organization")
                            ? "Organizações"
                            : owner.path("id").asLong()
                                            == ((Number) account.get("githubId")).longValue()
                                    ? "Pessoais"
                                    : "Colaborações";
            items.add(
                    Map.of(
                            "id",
                            row.path("id").asLong(),
                            "name",
                            row.path("full_name").asText(),
                            "category",
                            category,
                            "branch",
                            row.path("default_branch").asText(),
                            "writable",
                            row.path("permissions").path("push").asBoolean()
                                    && !row.path("archived").asBoolean()));
        }
        return Map.of("items", items, "more", items.size() == 50);
    }

    @GetMapping("/catalog/{repo}/branches")
    Object branches(
            HttpServletRequest req,
            @PathVariable int repo,
            @RequestParam(defaultValue = "1") int page) {
        if (page < 1) throw invalidInput();
        var token = github.token(security.actor(req).id());
        var name = github.writable(token, repo).path("full_name").asText();
        var items = new ArrayList<String>();
        for (var branch :
                github.get(token, "repos/" + name + "/branches?per_page=100&page=" + page))
            items.add(branch.path("name").asText());
        return Map.of("items", items, "more", items.size() == 100);
    }

    record Submission(
            @NotBlank String teamId,
            @Positive int repositoryId,
            @NotBlank String branch,
            @NotNull @Pattern(regexp = ProjectsService.WORKFLOW) String workflowFile) {}

    @PostMapping("/requests")
    Object submit(HttpServletRequest req, @RequestBody @Valid Submission input) {
        var actor = security.actor(req);
        String team = id(input.teamId());
        teams.access(actor, team, "project.write");
        String branch = ProjectsService.branch(input.branch());
        int repo = input.repositoryId();
        String token = github.token(actor.id());
        String name = github.writable(token, repo).path("full_name").asText();
        github.workflow(token, repo, input.workflowFile());
        github.get(token, "repos/" + name + "/branches/" + GitHubClient.encode(branch));
        return db.write(
                () -> {
                    teams.access(security.actor(req), team, "project.write");
                    String key = newId();
                    db.update(
                            "insert into"
                                + " repository_request(id,user_id,team_id,repo_id,full_name,branch,workflow_file)"
                                + " values(?,?,?,?,?,?,?)",
                            key,
                            actor.id(),
                            team,
                            repo,
                            name,
                            branch,
                            input.workflowFile());
                    db.audit(requestId(req), actor.id(), team, key, "REPO_REQUESTED", "SUCCESS");
                    return Map.of("id", key);
                });
    }

    @GetMapping("/requests")
    Object pending(HttpServletRequest req) {
        TeamsService.admin(security.actor(req));
        return db.all(
                "select r.*,t.name team_name,u.email from repository_request r join team t on"
                    + " t.id=r.team_id join app_user u on u.id=r.user_id order by r.created_at");
    }

    @PostMapping("/requests/{key}/approve")
    Object approve(HttpServletRequest req, @PathVariable String key) {
        TeamsService.admin(security.actor(req));
        var row = db.one("select * from repository_request where id=?", id(key));
        if (row == null) throw missing();
        String team = str(row, "teamId"), uid = str(row, "userId"), name = str(row, "fullName");
        int repo = num(row, "repoId");
        String token = github.token(uid);
        var source = github.writable(token, repo);
        if (!source.path("full_name").asText().equals(name)) throw missing();
        github.workflow(token, repo, str(row, "workflowFile"));
        github.get(token, "repos/" + name + "/branches/" + GitHubClient.encode(str(row, "branch")));
        return db.write(
                () -> {
                    TeamsService.admin(security.actor(req));
                    var active = db.one("select id,admin from app_user where id=? and active", uid);
                    if (active == null) throw missing();
                    if (!flag(active, "admin")) {
                        var member =
                                db.one(
                                        "select role::text,leader,capabilities from membership"
                                                + " where user_id=? and team_id=?",
                                        uid,
                                        team);
                        if (member == null
                                || !TeamsService.effective(member).contains("project.write"))
                            throw missing();
                    }
                    if (db.update("delete from repository_request where id=?", key) != 1)
                        throw missing();
                    var current = db.one("select * from approved_repo where id=?", repo);
                    if (current == null) {
                        teams.approve(
                                req,
                                new TeamsController.Repository(
                                        repo,
                                        String.valueOf(source.path("owner").path("id").asLong()),
                                        name,
                                        str(row, "workflowFile"),
                                        List.of(str(row, "branch")),
                                        "ghcr.io/" + name.toLowerCase(Locale.ROOT)));
                    } else {
                        if (!name.equals(current.get("fullName"))
                                || !row.get("workflowFile").equals(current.get("workflowFile"))
                                || !("ghcr.io/" + name.toLowerCase(Locale.ROOT))
                                        .equals(current.get("image")))
                            throw problem(
                                    409,
                                    "REPO_POLICY",
                                    "O workflow ou a imagem diverge da aprovação deste"
                                            + " repositório.");
                        db.update(
                                "update approved_repo set branches=array_append(branches,?) where"
                                        + " id=? and not (?=any(branches))",
                                row.get("branch"),
                                repo,
                                row.get("branch"));
                    }
                    db.update(
                            """
insert into team_repo(team_id,repo_id,branches) values (?,?,array[?]::text[])
on conflict(team_id,repo_id) do update set branches=
array(select distinct unnest(team_repo.branches || excluded.branches))
""",
                            team,
                            repo,
                            row.get("branch"));
                    db.audit(
                            requestId(req),
                            security.actor(req).id(),
                            team,
                            String.valueOf(repo),
                            "REPO_LINKED",
                            "SUCCESS");
                    return Map.of("approved", true);
                });
    }

    @DeleteMapping("/requests/{key}")
    Object reject(HttpServletRequest req, @PathVariable String key) {
        return db.write(
                () -> {
                    var actor = security.actor(req);
                    TeamsService.admin(actor);
                    var row =
                            db.one(
                                    "delete from repository_request where id=? returning team_id",
                                    id(key));
                    if (row == null) throw missing();
                    db.audit(
                            requestId(req),
                            actor.id(),
                            str(row, "teamId"),
                            key,
                            "REPO_REJECTED",
                            "SUCCESS");
                    return Map.of("approved", false);
                });
    }
}
