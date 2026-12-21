import { meta } from "@/lib/page-meta";
import { useNavigationTrail } from "@/hooks/useNavigationTrail";
import { createFileRoute, Link } from "@tanstack/react-router";
import { GitBranch, Package } from "lucide-react";
import { Badge, Btn, LoadingRows, Title } from "@/components/tp/ui";

import {
  usePanel,
  usePanelResource,
  phaseName,
  message,
  type Page,
  type Project,
} from "@/api/live";
import { when } from "@/lib/project-activity";

type Filter = "q" | "estado" | "versao" | "de" | "ate";
type Search = Partial<Record<Filter, string>>;
const fields: Filter[] = ["q", "estado", "versao", "de", "ate"];
export const Route = createFileRoute("/_app/projetos/")({
  validateSearch: (raw: Record<string, unknown>): Search => {
    const search: Search = {};
    for (const key of fields) if (typeof raw[key] === "string" && raw[key]) search[key] = raw[key];
    return search;
  },
  head: () => meta("Projetos", "Atividade e versões em produção da sua equipe."),
  component: Projects,
});
const control = "tp-field mt-1 block";
function Projects() {
  const navigationTrail = useNavigationTrail();
  const search = Route.useSearch();
  const navigate = Route.useNavigate();
  function set(key: Filter, value: string) {
    void navigate({
      to: ".",
      replace: true,
      search: (previous) => ({ ...previous, [key]: value || undefined }),
    });
  }
  const { me, team, can } = usePanel();
  const result = usePanelResource<Page<Project>>(
    "projects?limit=100&teamId=" + team?.id,
    !!team,
    me.workerEnabled ? 5000 : 0,
  );
  const projects = (result.isError ? [] : (result.data?.items ?? [])).map((p) => {
    const op = p.latestOperation;
    const date = new Date(op?.updatedAt ?? p.createdAt);
    return {
      id: p.id,
      name: p.name,
      repo: p.fullName || String(p.repositoryId),
      branch: p.branch,
      result: phaseName(op),
      active: p.activeSha?.slice(0, 7) || "—",
      activeSha: p.activeSha ?? "",
      attempt: (op?.sha || op?.expectedSha)?.slice(0, 7) || "—",
      updated: new Date(date.getTime() - date.getTimezoneOffset() * 60000)
        .toISOString()
        .slice(0, 16),
    };
  });
  if (!team)
    return <Title caption="Crie uma equipe ou aceite um convite para começar.">Projetos</Title>;
  const invalid = !!(search.de && search.ate && search.de > search.ate);
  const rows = projects
    .filter(
      (p) =>
        (!search.q ||
          (p.name + " " + p.repo).toLowerCase().includes(search.q.trim().toLowerCase())) &&
        (!search.estado || search.estado === p.result) &&
        (!search.versao || p.activeSha.startsWith(search.versao.trim().toLowerCase())) &&
        (!search.de || p.updated >= search.de) &&
        (!search.ate || p.updated <= search.ate),
    )
    .sort((a, b) => b.updated.localeCompare(a.updated));
  const latest = rows[0];
  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-4">
        <Title caption={team.name}>Projetos</Title>
        {can("project.write") && (
          <Btn to="/projetos/novo" kind="primary">
            Novo projeto
          </Btn>
        )}
      </div>
      {latest && (
        <section className="overflow-hidden rounded-lg border border-panel-line bg-panel text-panel-foreground">
          <div className="flex flex-wrap items-start justify-between gap-4 p-6">
            <div>
              <h2 className="text-xs font-medium uppercase tracking-wider text-panel-accent">
                Atividade mais recente
              </h2>
              <p className="mt-2 text-2xl font-bold">{latest.name}</p>
              <p className="text-sm text-panel-muted">
                {latest.repo} · {latest.branch}
              </p>
            </div>
            <Badge
              tone={
                latest.result === "Falhou" ? "bad" : latest.result === "Publicada" ? "ok" : "warn"
              }
            >
              {latest.result}
            </Badge>
          </div>
          <dl className="grid grid-cols-2 border-t border-panel-line sm:grid-cols-3">
            {[
              ["Commit da tentativa", latest.attempt],
              ["Versão ativa", latest.active],
              ["Atualizado em", when(latest.updated)],
            ].map(([k, v]) => (
              <div
                key={k}
                className="min-w-0 border-panel-line p-4 max-sm:first:border-r max-sm:last:col-span-2 max-sm:last:border-t sm:not-last:border-r"
              >
                <dt className="text-xs text-panel-muted">{k}</dt>
                <dd className="mt-1 font-mono text-sm">{v}</dd>
              </div>
            ))}
          </dl>
          {latest.result === "Falhou" && (
            <p className="border-t border-panel-line p-4 text-sm text-panel-muted">
              A tentativa falhou.{" "}
              {latest.active !== "—" && "Versão ativa registrada: " + latest.active}
            </p>
          )}
        </section>
      )}
      <section
        aria-label="Filtros da atividade"
        className="space-y-4 rounded-lg border border-border bg-card p-5"
      >
        <div className="flex items-center justify-between">
          <h2 className="font-bold">Filtrar atividade</h2>
          {Object.values(search).some(Boolean) && (
            <button
              className="tp-text-action text-primary"
              onClick={() => navigate({ to: ".", search: {} })}
            >
              Limpar filtros
            </button>
          )}
        </div>
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
          <label className="min-w-0 text-sm font-medium">
            Projeto
            <input
              className={control}
              placeholder="Nome ou repositório"
              value={search.q ?? ""}
              onChange={(e) => set("q", e.target.value)}
            />
          </label>
          <label className="min-w-0 text-sm font-medium">
            Última tentativa
            <select
              className={control}
              value={search.estado ?? ""}
              onChange={(e) => set("estado", e.target.value)}
            >
              <option value="">Todas</option>
              <option>Publicada</option>
              <option>Falhou</option>
              <option>Na fila</option>
              <option>Em execução</option>
              <option>Verificando resultado</option>
              <option>Sem deploy</option>
            </select>
          </label>
          <label className="min-w-0 text-sm font-medium">
            Versão ativa
            <input
              className={control}
              placeholder="SHA do commit"
              value={search.versao ?? ""}
              onChange={(e) => set("versao", e.target.value)}
            />
          </label>
          <label className="min-w-0 text-sm font-medium">
            Início do período
            <input
              className={control}
              type="datetime-local"
              max={search.ate}
              value={search.de ?? ""}
              onChange={(e) => set("de", e.target.value)}
            />
          </label>
          <label className="min-w-0 text-sm font-medium">
            Fim do período
            <input
              className={control}
              type="datetime-local"
              min={search.de}
              value={search.ate ?? ""}
              onChange={(e) => set("ate", e.target.value)}
            />
          </label>
        </div>
        {invalid && (
          <p role="alert" className="text-sm text-destructive">
            Escolha um fim de período igual ou posterior ao início.
          </p>
        )}
      </section>
      <section
        aria-labelledby="projects-heading"
        aria-busy={result.isPending}
        className="space-y-3"
      >
        <h2 id="projects-heading" className="text-lg font-bold" aria-live="polite">
          {result.isPending || result.isError
            ? "Lista de projetos"
            : `${rows.length} ${rows.length === 1 ? "projeto" : "projetos"}`}
        </h2>
        {result.isPending ? (
          <LoadingRows label="Atualizando a lista de projetos" />
        ) : result.error ? (
          <p role="alert" className="rounded-lg border border-border bg-card p-5 text-sm">
            {message(result.error)}
          </p>
        ) : rows.length > 0 ? (
          <div className="overflow-hidden rounded-lg border border-border bg-card">
            <div
              aria-hidden="true"
              className="hidden grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)_minmax(0,1.4fr)] gap-4 border-b border-border bg-muted/40 px-4 py-2 text-xs font-medium text-muted-foreground lg:grid"
            >
              <span>Projeto</span>
              <span>Última tentativa</span>
              <span>Versão ativa</span>
              <span>Atualizado em</span>
            </div>
            <ul className="divide-y divide-border">
              {rows.map((p) => (
                <li
                  key={p.id}
                  className="grid gap-3 px-4 py-3 hover:bg-muted/30 focus-within:bg-muted/30 lg:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)_minmax(0,1.4fr)] lg:items-center lg:gap-4"
                >
                  <div className="flex min-w-0 items-center gap-3">
                    <Package size={20} aria-hidden className="shrink-0 text-muted-foreground" />
                    <div className="min-w-0">
                      <h3 className="break-words font-semibold text-primary">
                        <Link
                          state={{ navigationTrail }}
                          to="/projetos/atividade/$id"
                          params={{ id: p.id }}
                          className="hover:underline"
                        >
                          {p.name}
                        </Link>
                      </h3>
                      <p className="flex flex-wrap items-center gap-x-2 text-xs text-muted-foreground">
                        <span>{p.repo}</span>
                        <span className="inline-flex items-center gap-1">
                          <GitBranch size={12} aria-hidden />
                          <span className="sr-only">Branch </span>
                          {p.branch}
                        </span>
                      </p>
                    </div>
                  </div>
                  <dl className="grid grid-cols-2 gap-3 text-sm sm:grid-cols-3 lg:contents">
                    <div>
                      <dt className="mb-1 text-xs text-muted-foreground lg:sr-only">
                        Última tentativa
                      </dt>
                      <dd>
                        <Badge
                          tone={
                            p.result === "Falhou" ? "bad" : p.result === "Publicada" ? "ok" : "warn"
                          }
                        >
                          {p.result}
                        </Badge>
                      </dd>
                    </div>
                    <div>
                      <dt className="mb-1 text-xs text-muted-foreground lg:sr-only">
                        Versão ativa
                      </dt>
                      <dd>
                        <code>{p.active}</code>
                      </dd>
                    </div>
                    <div className="col-span-2 sm:col-span-1">
                      <dt className="mb-1 text-xs text-muted-foreground lg:sr-only">
                        Atualizado em
                      </dt>
                      <dd>
                        <time dateTime={p.updated}>{when(p.updated)}</time>
                      </dd>
                    </div>
                  </dl>
                </li>
              ))}
            </ul>
          </div>
        ) : (
          !invalid && (
            <p className="rounded-lg border border-border bg-card p-5 text-sm text-muted-foreground">
              {Object.values(search).some(Boolean)
                ? "Nenhum projeto corresponde aos filtros selecionados."
                : "Esta equipe ainda não tem projetos."}
            </p>
          )
        )}
      </section>
    </>
  );
}
