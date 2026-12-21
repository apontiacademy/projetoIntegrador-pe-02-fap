import { meta } from "@/lib/page-meta";
import { usePanel, write, useTask, useResource, message } from "@/api/live";
import { useRef, useState } from "react";
import { createFileRoute, Link, useNavigate } from "@tanstack/react-router";
import { SlidersHorizontal } from "lucide-react";
import { Actions, Btn, Card, Title } from "@/components/tp/ui";
import { useDraft } from "@/hooks/useDraft";
import { SourcePicker } from "@/components/tp/source-picker";
import { healthPathPattern } from "@/lib/project-fields";

export const Route = createFileRoute("/_app/projetos/novo")({
  validateSearch: (raw: Record<string, unknown>): { repo?: string } =>
    raw["repo"] != null ? { repo: String(raw["repo"]) } : {},
  head: () => meta("Novo projeto", "Cadastre um novo projeto."),
  component: Page,
});

function Page() {
  const { draft, setDraft, env, sources, sourceError, sourcesLoading } = useDraft();
  const navigate = useNavigate();
  const { team, can, me } = usePanel();
  const linked = useResource<{ connected: boolean }>(
    "github/account",
    me.workerEnabled && can("deploy.run"),
  );
  const { run, busy, error } = useTask();
  const attempt = useRef<{ draft: typeof draft; env: typeof env; key: string } | null>(null);
  const [pending, setPending] = useState<"save" | "deploy">();
  const [incomplete, setIncomplete] = useState<{ id: string; reason: string }>();
  if (!team || !can("project.write"))
    return <Card>Selecione uma equipe com permissão de cadastro.</Card>;
  const repository = sources.find((source) => source.name === draft.repo);
  const ready =
    !busy &&
    !incomplete &&
    Boolean(
      repository?.branches.includes(draft.branch) &&
      draft.workflow === repository?.workflow &&
      env.length,
    );
  const readyToDeploy = ready && can("deploy.run") && me.workerEnabled && linked.data?.connected;
  function field(key: "name" | "port" | "health", label: string, placeholder?: string) {
    return (
      <label className="block text-sm font-medium">
        {label}
        <input
          required
          type={key === "port" ? "number" : "text"}
          min={key === "port" ? 1 : undefined}
          max={key === "port" ? 65535 : undefined}
          step={key === "port" ? 1 : undefined}
          minLength={key === "name" ? 2 : undefined}
          maxLength={key === "name" ? 100 : key === "health" ? 128 : undefined}
          pattern={key === "health" ? healthPathPattern : undefined}
          title={key === "health" ? "Informe um caminho como /health ou /api/status." : undefined}
          className="tp-field mt-1 block"
          value={draft[key]}
          placeholder={placeholder}
          onChange={(e) => setDraft({ ...draft, [key]: e.target.value })}
        />
      </label>
    );
  }
  return (
    <>
      <Title caption={team.name}>Novo projeto</Title>
      {error && (
        <p role="alert" className="text-destructive">
          {error}
        </p>
      )}
      {can("deploy.run") && (!me.workerEnabled || !linked.data?.connected) && (
        <p>
          {!me.workerEnabled ? (
            "O motor de deploy está desativado. Você pode salvar o projeto."
          ) : linked.isPending ? (
            "Verificando sua conexão com o GitHub…"
          ) : (
            <Link to="/conta/vinculada" className="text-primary underline">
              Conecte sua conta ao GitHub para publicar.
            </Link>
          )}
        </p>
      )}
      {sourceError && (
        <p role="alert" className="text-destructive">
          {message(sourceError)}
        </p>
      )}
      {!sourcesLoading && !sourceError && sources.length === 0 && (
        <Btn to="/repositorios">Solicitar habilitação de repositório</Btn>
      )}
      {incomplete ? (
        <Card title="Projeto salvo">
          <p role="alert">O deploy não foi confirmado. {incomplete.reason}</p>
          <Link
            to="/projetos/atividade/$id"
            params={{ id: incomplete.id }}
            className="tp-button bg-primary text-primary-foreground hover:bg-primary/90"
          >
            Conferir o histórico do projeto
          </Link>
        </Card>
      ) : (
        <form
          className="max-w-3xl space-y-5"
          aria-busy={busy}
          onSubmit={(event) => {
            event.preventDefault();
            const button = (event.nativeEvent as SubmitEvent).submitter;
            const deploy = button?.getAttribute("value") === "deploy";
            if (!ready || !repository || (deploy && !readyToDeploy)) return;
            setPending(deploy ? "deploy" : "save");
            void run(async () => {
              if (attempt.current?.draft !== draft || attempt.current.env !== env)
                attempt.current = { draft, env, key: crypto.randomUUID() };
              const created = await write<{ id: string }>(
                "projects",
                {
                  name: draft.name.trim(),
                  teamId: team.id,
                  repositoryId: Number(repository.id),
                  branch: draft.branch,
                  workflowFile: draft.workflow,
                  healthPath: draft.health,
                  internalPort: Number(draft.port),
                  initialEnv: env,
                },
                "POST",
                { idempotencyKey: attempt.current.key },
              );
              if (deploy) {
                try {
                  await write("projects/" + created.id + "/deployments", {}, "POST", {
                    idempotencyKey: crypto.randomUUID(),
                  });
                } catch (err) {
                  setIncomplete({ id: created.id, reason: message(err) });
                  return;
                }
              }
              await navigate({ to: "/projetos/atividade/$id", params: { id: created.id } });
            }).finally(() => setPending(undefined));
          }}
        >
          <fieldset disabled={busy} className="space-y-5">
            <Card title="Origem e execução">
              {field("name", "Nome do projeto", "Ex.: API de pedidos")}
              <SourcePicker
                label="Repositório"
                placeholder={sourcesLoading ? "Carregando repositórios…" : "Procurar repositório"}
                disabled={sourcesLoading || !!sourceError || sources.length === 0}
                value={draft.repo}
                options={sources}
                onSelect={(repo) =>
                  setDraft({
                    ...draft,
                    repo,
                    workflow: sources.find((s) => s.name === repo)?.workflow ?? "",
                    branch: repo === draft.repo ? draft.branch : "",
                  })
                }
              />
              <SourcePicker
                label="Branch"
                placeholder={repository ? "Procurar branch" : "Selecione um repositório primeiro"}
                disabled={!repository}
                value={draft.branch}
                options={(repository?.branches ?? []).map((name) => ({ name }))}
                onSelect={(branch) => setDraft({ ...draft, branch })}
              />
              <label className="grid gap-1">
                Workflow aprovado
                <input className="tp-field" readOnly value={repository?.workflow ?? ""} />
              </label>
              <div className="grid gap-3 sm:grid-cols-2">
                {field("port", "Porta interna")}
                {field("health", "Rota de saúde")}
              </div>
              <p className="text-sm text-muted-foreground">
                A plataforma reserva a porta externa ao salvar.
              </p>
            </Card>
            <section className="flex flex-wrap items-center justify-between gap-4 rounded-lg border border-primary/40 bg-primary/5 p-5">
              <div>
                <h2 className="font-semibold">Variáveis de ambiente</h2>
                <p className="mt-1 text-sm text-muted-foreground">
                  {env.length
                    ? "Variáveis configuradas: " + env.length
                    : "Adicione pelo menos uma variável para salvar o projeto."}
                </p>
              </div>
              {!busy && (
                <Btn to="/projetos/variaveis-iniciais" kind="primary">
                  <SlidersHorizontal size={16} aria-hidden className="mr-2" />
                  Configurar variáveis de ambiente
                </Btn>
              )}
            </section>
            <Actions>
              <button
                type="submit"
                disabled={!ready}
                className="tp-button border border-border bg-card hover:bg-muted"
              >
                {pending === "save" && busy ? "Salvando projeto…" : "Salvar projeto"}
              </button>
              <button
                type="submit"
                disabled={!readyToDeploy}
                value="deploy"
                className="tp-button bg-primary text-primary-foreground hover:bg-primary/90"
              >
                {pending === "deploy" && busy
                  ? "Salvando e solicitando deploy…"
                  : "Salvar e fazer deploy"}
              </button>
            </Actions>
          </fieldset>
        </form>
      )}
    </>
  );
}
