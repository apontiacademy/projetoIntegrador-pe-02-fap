import { useState } from "react";
import { Link, useNavigate } from "@tanstack/react-router";
import {
  ChevronRight,
  CircleCheck,
  CircleDashed,
  CircleMinus,
  CircleX,
  ExternalLink,
  GitCommitHorizontal,
  LoaderCircle,
  RotateCcw,
  UserRound,
} from "lucide-react";
import {
  message,
  read,
  write,
  useResource,
  usePanel,
  useTask,
  phaseName,
  primary,
  secondary,
  type Project,
  type Op,
  type Page,
} from "@/api/live";
import { Title, Badge, Card, Actions, LoadingRows } from "./ui";
import { envKeyPattern, envLimit, envValueLimit, healthPathPattern } from "@/lib/project-fields";
import { useConfirmation } from "@/hooks/useConfirmation";
import { ApiError } from "@/api/http-client";
import { operationPending, useDeploymentStatus } from "@/hooks/useDeploymentStatus";
import { DeploymentLogs } from "./deployment-logs";

type AcceptedOperation = { id: string; statusUrl: string };

export type ProjectTab = "historico" | "variaveis" | "configuracoes" | "logs";
const phases: Record<string, string> = {
  DISPATCHING: "Identificando execução",
  BUILDING: "GitHub Actions",
  PUBLISHING: "Publicação na VPS",
};

const buildStates: Record<string, string> = {
  queued: "Na fila",
  pending: "Aguardando",
  in_progress: "Em andamento",
  completed: "Concluído",
  success: "Concluído",
  failure: "Falhou",
  cancelled: "Cancelado",
  skipped: "Ignorado",
  timed_out: "Tempo esgotado",
  action_required: "Requer ação",
};

const disclosure =
  "flex min-h-11 cursor-pointer list-none items-center gap-2 py-2 font-medium hover:text-primary focus-visible:outline-2 focus-visible:outline-ring [&::-webkit-details-marker]:hidden";

function DisclosureIcon() {
  return (
    <ChevronRight
      aria-hidden
      className="size-4 shrink-0 text-muted-foreground motion-safe:transition-transform group-open/section:rotate-90"
    />
  );
}

function buildIndicator(state: string) {
  switch (state) {
    case "success":
      return [CircleCheck, "text-status-indicator-ok"] as const;
    case "failure":
    case "timed_out":
    case "action_required":
      return [CircleX, "text-status-indicator-bad"] as const;
    case "in_progress":
      return [LoaderCircle, "text-primary"] as const;
    case "skipped":
    case "cancelled":
      return [CircleMinus, "text-muted-foreground"] as const;
    default:
      return [CircleDashed, "text-muted-foreground"] as const;
  }
}

function BuildState({ item }: { item: { status: string; conclusion: string } }) {
  const state = item.conclusion || item.status;
  const [Icon, color] = buildIndicator(state);
  return (
    <span className={`inline-flex items-center gap-1.5 text-xs font-medium ${color}`}>
      <Icon
        aria-hidden
        className={`size-4 shrink-0 ${state === "in_progress" ? "motion-safe:animate-spin" : ""}`}
      />
      {buildStates[state] ?? (state || "Aguardando")}
    </span>
  );
}

function BuildProgress({ progress }: { progress: NonNullable<Op["buildProgress"]> }) {
  return (
    <details className="group/section">
      <summary className={disclosure}>
        <DisclosureIcon />
        <span className="flex-1">Build da imagem</span>
        <BuildState item={progress} />
      </summary>
      {progress.jobs.length === 0 && (
        <p className="pb-3 text-muted-foreground">Aguardando as etapas do workflow.</p>
      )}
      <ul className="space-y-3 pb-3 empty:hidden">
        {progress.jobs.map((job, index) => (
          <li key={index} className="overflow-hidden rounded-md border border-border">
            <p className="flex flex-wrap items-center justify-between gap-2 bg-muted px-3 py-2 font-medium">
              <span>{job.name || "Job"}</span>
              <BuildState item={job} />
            </p>
            <ol className="divide-y divide-border">
              {job.steps.map((step, stepIndex) => (
                <li
                  key={stepIndex}
                  className="grid grid-cols-[auto_1fr] items-center gap-x-3 gap-y-1 px-3 py-2 sm:grid-cols-[auto_1fr_auto] hover:bg-muted/50"
                >
                  <span
                    className="w-5 text-right text-xs tabular-nums text-muted-foreground"
                    aria-hidden
                  >
                    {String(stepIndex + 1).padStart(2, "0")}
                  </span>
                  <span>{step.name || `Etapa ${stepIndex + 1}`}</span>
                  <span className="col-start-2 flex sm:col-start-3">
                    <BuildState item={step} />
                  </span>
                </li>
              ))}
            </ol>
          </li>
        ))}
      </ul>
      {progress.truncated && (
        <p className="pb-3 text-muted-foreground">
          Algumas etapas ficaram fora do limite de exibição.
        </p>
      )}
    </details>
  );
}

function operationLabel(op: Op) {
  const label =
    op.type === "ROLLBACK" ? "Restauração" : op.type === "DELETE" ? "Exclusão" : "Deploy";
  return op.operationNumber ? `${label} #${op.operationNumber}` : label;
}

function OperationData({ id, sha, digest }: { id: string; sha: Op["sha"]; digest: Op["digest"] }) {
  return (
    <dl className="grid gap-x-4 gap-y-1 pb-3 text-sm wrap-anywhere sm:grid-cols-[auto_minmax(0,1fr)]">
      {[
        ["Operação", id],
        ["Commit", sha],
        ["Imagem", digest],
      ].map(
        ([label, value]) =>
          value && (
            <div key={label} className="contents">
              <dt className="text-muted-foreground">{label}</dt>
              <dd className="select-all max-sm:mb-2">
                <code>{value}</code>
              </dd>
            </div>
          ),
      )}
    </dl>
  );
}

function OriginOperation({ projectPath, sourceId }: { projectPath: string; sourceId: string }) {
  const [open, setOpen] = useState(false);
  const origin = useResource<Op>(
    `${projectPath}/deployments/${encodeURIComponent(sourceId)}`,
    open,
  );
  const op = origin.data;
  return (
    <details className="group/section" onToggle={(e) => setOpen(e.currentTarget.open)}>
      <summary className={disclosure}>
        <DisclosureIcon />
        <span>Origem da restauração{op && ` · ${operationLabel(op)}`}</span>
      </summary>
      {open && (
        <div className="space-y-2">
          {origin.isPending && <p role="status">Consultando a operação de origem…</p>}
          {origin.error && <p role="alert">{message(origin.error)}</p>}
          {op?.actorName && <p>Solicitado por {op.actorName}</p>}
          <OperationData id={sourceId} sha={op?.sha} digest={op?.digest} />
        </div>
      )}
    </details>
  );
}

function Evidence({
  op,
  repo,
  projectPath,
  history = false,
}: {
  op: Op;
  repo: string | undefined;
  projectPath: string;
  history?: boolean;
}) {
  const sha = op.sha || op.expectedSha;
  const summary = (
    <span className="flex min-w-0 flex-1 flex-col gap-1.5">
      <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <span className="text-base font-semibold">{operationLabel(op)}</span>
        <Badge tone={op.status === "SUCCEEDED" ? "ok" : op.status === "FAILED" ? "bad" : "warn"}>
          {phaseName(op)}
        </Badge>
        {history && op.active && (
          <span className="text-xs text-status-indicator-ok">Versão ativa</span>
        )}
        <time
          className="text-xs font-normal tabular-nums text-muted-foreground sm:ml-auto"
          dateTime={op.updatedAt}
        >
          {op.healthUrl && op.status === "SUCCEEDED" && (
            <span className={history ? "sr-only" : undefined}>Publicação confirmada em </span>
          )}
          {new Date(op.updatedAt).toLocaleString("pt-BR")}
        </time>
      </span>
      <span className="flex flex-wrap items-center gap-x-4 gap-y-1 font-normal text-muted-foreground">
        <span className="inline-flex items-center gap-1.5">
          <UserRound aria-hidden className="size-3.5 shrink-0" />
          Solicitado por {op.actorName || "Conta indisponível"}
        </span>
        {sha && (
          <span className="inline-flex items-center gap-1.5" title={sha}>
            <GitCommitHorizontal aria-hidden className="size-4 shrink-0" />
            <span className="sr-only">Commit</span>
            <code>{sha.slice(0, 8)}</code>
          </span>
        )}
      </span>
    </span>
  );
  const details = (
    <div className="divide-y divide-border">
      {op.buildProgress && <BuildProgress progress={op.buildProgress} />}
      {op.type === "ROLLBACK" && op.sourceId && (
        <OriginOperation projectPath={projectPath} sourceId={op.sourceId} />
      )}
      {history ? (
        <div className="pt-3">
          <OperationData id={op.id} sha={sha} digest={op.digest} />
        </div>
      ) : (
        <details className="group/section">
          <summary className={disclosure}>
            <DisclosureIcon />
            Dados da operação
          </summary>
          <OperationData id={op.id} sha={sha} digest={op.digest} />
        </details>
      )}
    </div>
  );
  const links = (
    <div className="flex flex-wrap items-center gap-x-5 gap-y-2 empty:hidden">
      {op.healthUrl && (
        <span className="inline-flex flex-wrap items-center gap-x-2">
          <span className="text-muted-foreground">Healthcheck</span>
          <a
            className="inline-flex items-center gap-1.5 text-primary hover:underline"
            href={op.healthUrl}
            target="_blank"
            rel="noreferrer"
          >
            <code>{op.healthUrl}</code>
            <ExternalLink aria-hidden className="size-3.5 shrink-0" />
          </a>
        </span>
      )}
      {op.runId && repo && (
        <a
          className="inline-flex items-center gap-1.5 text-primary hover:underline"
          target="_blank"
          rel="noreferrer"
          href={"https://github.com/" + repo + "/actions/runs/" + op.runId}
        >
          GitHub Actions #{op.runId} · Tentativa {op.runAttempt ?? 1}
          <ExternalLink aria-hidden className="size-3.5 shrink-0" />
        </a>
      )}
    </div>
  );
  const feedback = (
    <>
      {op.status === "RECONCILING" ? (
        <p>Resultado ainda desconhecido. A plataforma está verificando a publicação na VPS.</p>
      ) : op.phase && op.status !== "SUCCEEDED" ? (
        <p>{phases[op.phase] ?? op.phase}</p>
      ) : null}
      {op.errorCode && (
        <p role="alert" className="text-status-indicator-bad">
          Motivo da falha · {op.errorCode}
        </p>
      )}
    </>
  );
  if (history)
    return (
      <details className="group/history min-w-0 flex-1 text-sm wrap-anywhere">
        <summary className={disclosure}>
          <ChevronRight
            aria-hidden
            className="size-4 shrink-0 text-muted-foreground motion-safe:transition-transform group-open/history:rotate-90"
          />
          {summary}
        </summary>
        <div className="space-y-3 pt-2 sm:pl-6">
          {feedback}
          {links}
          {details}
        </div>
      </details>
    );
  return (
    <div className="space-y-3 text-sm wrap-anywhere [--primary:var(--panel-accent)] [--border:var(--panel-line)] [--muted:var(--panel-raised)] [--muted-foreground:var(--panel-muted)] [--status-indicator-ok:var(--status-ok)] [--status-indicator-bad:var(--status-bad)]">
      {summary}
      {feedback}
      {links}
      <div className="border-t border-border">{details}</div>
    </div>
  );
}
export function Deployment({
  id,
  selectedTab,
  onTabChange,
}: {
  id: string;
  selectedTab: ProjectTab;
  onTabChange: (tab: ProjectTab) => void;
}) {
  const requestConfirmation = useConfirmation();
  const path = "projects/" + encodeURIComponent(id);
  const navigate = useNavigate();
  const { me, team } = usePanel();
  const enabled = me.workerEnabled;
  const account = useResource<{ connected: boolean }>("github/account", enabled);
  const mayPublish = enabled && account.data?.connected;
  const info = useResource<Project>(path);
  const project = info.data;
  const [accepted, setAccepted] = useState<AcceptedOperation>();
  const existing = project?.latestOperation;
  const statusUrl = accepted?.statusUrl.startsWith(`/api/v1/${path}/operations/`)
    ? accepted.statusUrl
    : operationPending(existing)
      ? `/api/v1/${path}/operations/${existing?.id}`
      : undefined;
  const status = useDeploymentStatus(path, statusUrl);
  const can = (s: string) => project?.capabilities.includes(s);
  const tab =
    (selectedTab === "variaveis" && !can("secrets.write")) ||
    (selectedTab === "logs" && !can("logs.read"))
      ? "historico"
      : selectedTab;
  const tabs: [ProjectTab, string][] = [["historico", "Histórico"]];
  if (can("secrets.write")) tabs.push(["variaveis", "Variáveis"]);
  if (can("logs.read")) tabs.push(["logs", "Logs"]);
  tabs.push(["configuracoes", "Configurações"]);
  const [cursor, setCursor] = useState("");
  const history = useResource<Page<Op>>(
    path + "/deployments" + (cursor ? "?cursor=" + encodeURIComponent(cursor) : ""),
    !!project && tab === "historico",
  );
  const env = useResource<Page<{ key: string }>>(path + "/env", tab === "variaveis");
  const task = useTask(true);
  const [notice, setNotice] = useState("");
  const [githubReconnect, setGithubReconnect] = useState(false);
  const [key, setKey] = useState(""),
    [value, setValue] = useState("");
  const [confirm, setConfirm] = useState<{
    label: string;
    url: string;
    nonce: string;
    revision: string;
    remove: boolean;
    target: Op | undefined;
  }>();
  if (info.error && !project) return <p role="alert">{message(info.error)}</p>;
  if (!project) return <LoadingRows label="Carregando projeto" />;
  if (project.teamId !== team?.id)
    return <Card>Selecione a equipe deste projeto para abrir os detalhes.</Card>;
  const current = project.activeDeployment,
    latest = status.data ?? existing;
  const pending = (Boolean(statusUrl) && !status.data) || operationPending(latest);
  const envLimitReached =
    env.data?.items.length === envLimit && !env.data.items.some((entry) => entry.key === key);
  const ifMatch = '"' + project.configRevision + '"';
  function ask(label: string, url: string, options: { remove?: boolean; target?: Op } = {}) {
    setNotice("");
    setGithubReconnect(false);
    setConfirm({
      label,
      url,
      nonce: crypto.randomUUID(),
      revision: ifMatch,
      remove: !!options.remove,
      target: options.target,
    });
  }
  return (
    <>
      <Title
        caption={project.fullName + " · " + project.branch + " · Porta " + project.externalPort}
      >
        {project.name}
      </Title>
      {(can("deploy.run") || can("deploy.rollback")) && !mayPublish && (
        <Card>
          {!enabled ? (
            "O motor de deploy está desativado nesta instância."
          ) : account.isPending ? (
            "Verificando conexão com o GitHub…"
          ) : (
            <Link className="text-primary underline" to="/conta/vinculada">
              Conecte seus repositórios no GitHub para publicar.
            </Link>
          )}
        </Card>
      )}
      <Card title="Versão ativa" dark>
        {current ? (
          <Evidence key={current.id} op={current} repo={project.fullName} projectPath={path} />
        ) : (
          <p>Nenhuma versão publicada.</p>
        )}
        {latest && latest.id !== current?.id && (
          <div className="border-t border-panel-line pt-4">
            <h3 className="mb-3 text-xs font-medium uppercase tracking-wider text-panel-accent">
              Última tentativa
            </h3>
            <Evidence key={latest.id} op={latest} repo={project.fullName} projectPath={path} />
          </div>
        )}
        {status.dataUpdatedAt > 0 && (
          <p className="text-sm text-panel-muted">
            Última consulta da operação · {new Date(status.dataUpdatedAt).toLocaleString("pt-BR")}
          </p>
        )}
        {(status.error || info.error) && (
          <p role="alert" className="text-sm text-destructive">
            Não foi possível atualizar o estado do deploy. Exibindo a última informação confirmada.
          </p>
        )}
      </Card>
      {notice && (
        <p role="status" className="text-sm text-foreground">
          {notice}
        </p>
      )}
      {githubReconnect && (
        <Card>
          <p role="alert">
            O GitHub recusou a credencial ou ela está ausente. Nenhuma operação foi enfileirada.
          </p>
          <Link className="text-primary underline" to="/conta/vinculada">
            Renovar acesso aos repositórios
          </Link>
        </Card>
      )}
      {confirm ? (
        <Card title={confirm.label}>
          <p>
            {project.name} · {project.branch}
          </p>
          {confirm.target && (
            <dl className="grid gap-3 text-sm wrap-anywhere sm:grid-cols-2">
              <div>
                <dt>Versão de origem</dt>
                <dd>{operationLabel(confirm.target)}</dd>
              </div>
              <div>
                <dt>Commit</dt>
                <dd>
                  <code>{confirm.target.sha}</code>
                </dd>
              </div>
              <div>
                <dt>Porta interna da versão</dt>
                <dd>{confirm.target.internalPort}</dd>
              </div>
              <div>
                <dt>Caminho do healthcheck</dt>
                <dd>
                  <code>{confirm.target.healthPath}</code>
                </dd>
              </div>
              <div>
                <dt>Revisão de configuração das variáveis atuais</dt>
                <dd>{confirm.revision.slice(1, -1)}</dd>
              </div>
              <div className="sm:col-span-2">
                <dt>Digest da imagem</dt>
                <dd>
                  <code>{confirm.target.digest}</code>
                </dd>
              </div>
            </dl>
          )}
          {confirm.revision !== ifMatch && (
            <p role="alert" className="text-destructive">
              O projeto foi atualizado. Cancele e faça uma nova confirmação.
            </p>
          )}
          <Actions>
            <button
              className={secondary}
              disabled={task.busy}
              onClick={() => setConfirm(undefined)}
            >
              Cancelar
            </button>
            <button
              className={
                confirm.remove
                  ? "tp-button bg-destructive text-white hover:bg-destructive/90 disabled:opacity-50"
                  : primary
              }
              disabled={
                pending ||
                task.busy ||
                !(confirm.remove ? enabled : mayPublish) ||
                confirm.revision !== ifMatch
              }
              onClick={() =>
                task.run(async () => {
                  let result: AcceptedOperation;
                  try {
                    result = await write<AcceptedOperation>(
                      confirm.url,
                      {},
                      confirm.remove ? "DELETE" : "POST",
                      { ifMatch: confirm.revision, idempotencyKey: confirm.nonce },
                    );
                  } catch (error) {
                    if (error instanceof ApiError && error.code === "GITHUB_RECONNECT") {
                      setConfirm(undefined);
                      setGithubReconnect(true);
                      return;
                    }
                    if (!(error instanceof ApiError) || error.status >= 500) {
                      setNotice(
                        "O envio não foi confirmado. Tente novamente nesta confirmação para reutilizar o mesmo pedido.",
                      );
                    }
                    if (!(error instanceof ApiError) || error.code !== "OPERATION_ACTIVE")
                      throw error;
                    const fresh = await read<Project>(path);
                    if (!fresh.latestOperation) throw error;
                    const { id } = fresh.latestOperation;
                    setAccepted({ id, statusUrl: `/api/v1/${path}/operations/${id}` });
                    setConfirm(undefined);
                    setCursor("");
                    onTabChange("historico");
                    setNotice(
                      "Já havia uma operação solicitada. Acompanhando a operação existente.",
                    );
                    return;
                  }
                  setConfirm(undefined);
                  setCursor("");
                  if (confirm.remove) await navigate({ to: "/projetos" });
                  else {
                    setAccepted(result);
                    onTabChange("historico");
                    setNotice("Operação solicitada. Acompanhe o progresso no histórico.");
                  }
                })
              }
            >
              {task.busy
                ? "Enviando…"
                : confirm.remove
                  ? "Confirmar exclusão"
                  : "Confirmar operação"}
            </button>
          </Actions>
        </Card>
      ) : (
        <Actions>
          {can("deploy.run") && (
            <button
              className={primary}
              disabled={pending || task.busy || !mayPublish}
              onClick={() => ask("Publicar a versão atual da branch?", path + "/deployments")}
            >
              Fazer deploy
            </button>
          )}
          {tabs.map(([value, name]) => (
            <button
              key={value}
              type="button"
              aria-pressed={tab === value}
              className={secondary + " aria-pressed:border-primary aria-pressed:bg-primary/10"}
              onClick={() => onTabChange(value)}
            >
              {name}
            </button>
          ))}
        </Actions>
      )}
      {tab === "historico" && (
        <Card title="Histórico de deploys">
          {history.isPending && <LoadingRows label="Carregando histórico" />}
          {history.error && <p role="alert">{message(history.error)}</p>}
          {history.data?.items.length === 0 && <p>Nenhum deploy solicitado.</p>}
          <div className="divide-y divide-border empty:hidden">
            {history.data?.items.map((op) => (
              <div
                className="flex flex-col gap-2 py-2 md:flex-row md:items-start md:gap-5"
                key={op.id}
              >
                <Evidence
                  op={status.data?.id === op.id ? status.data : op}
                  repo={project.fullName}
                  projectPath={path}
                  history
                />
                {!op.active &&
                  op.status === "SUCCEEDED" &&
                  op.digest &&
                  op.sha &&
                  op.internalPort &&
                  op.healthPath &&
                  can("deploy.rollback") && (
                    <button
                      className={secondary + " gap-2 md:mt-3 md:shrink-0"}
                      disabled={pending || task.busy || !!confirm || !mayPublish}
                      onClick={() =>
                        ask(
                          "Restaurar com as variáveis atuais?",
                          path + "/deployments/" + op.id + "/rollback",
                          { target: op },
                        )
                      }
                    >
                      <RotateCcw aria-hidden className="size-4 shrink-0" />
                      Restaurar versão
                    </button>
                  )}
              </div>
            ))}
          </div>
          {cursor && (
            <button className={secondary} onClick={() => setCursor("")}>
              Mais recentes
            </button>
          )}
          {history.data?.nextCursor && (
            <button className={secondary} onClick={() => setCursor(history.data.nextCursor!)}>
              Mais antigas
            </button>
          )}
        </Card>
      )}
      {tab === "variaveis" && (
        <Card title="Variáveis de ambiente">
          <p>Os valores permanecem ocultos. As mudanças entram no próximo deploy.</p>
          {env.isPending && <LoadingRows label="Carregando variáveis" />}
          {env.error && <p role="alert">{message(env.error)}</p>}
          {env.data?.items.map((v) => (
            <div key={v.key} className="flex flex-wrap gap-3 items-center">
              <code>{v.key}</code>
              <button
                className={secondary}
                disabled={task.busy}
                aria-label={"Substituir " + v.key}
                onClick={() => {
                  setKey(v.key);
                  setValue("");
                }}
              >
                Substituir
              </button>
              <button
                className={secondary + " text-destructive"}
                disabled={task.busy}
                aria-label={"Remover " + v.key}
                onClick={() => {
                  requestConfirmation({
                    title: "Remover variável?",
                    description: `A variável ${v.key} será removida deste projeto.`,
                    label: "Remover variável",
                    destructive: true,
                    action: () =>
                      void task.run(async () => {
                        setNotice("");
                        await write(path + "/env/" + encodeURIComponent(v.key), {}, "DELETE", {
                          ifMatch,
                        });
                        setNotice(`Variável ${v.key} removida.`);
                      }),
                  });
                }}
              >
                Remover
              </button>
            </div>
          ))}
          <form
            className="grid max-w-2xl gap-3"
            aria-busy={task.busy}
            onSubmit={(e) => {
              e.preventDefault();
              if (task.busy || env.isPending || env.error || envLimitReached) return;
              setNotice("");
              void task.run(async () => {
                await write(path + "/env/" + encodeURIComponent(key), { value }, "PUT", {
                  ifMatch,
                });
                setKey("");
                setValue("");
                setNotice("Variável salva.");
              });
            }}
          >
            <label>
              Nome
              <input
                required
                className="tp-field"
                disabled={task.busy}
                maxLength={64}
                pattern={envKeyPattern}
                title="Use letras maiúsculas, números e sublinhado, começando por letra ou sublinhado."
                value={key}
                onChange={(e) => setKey(e.target.value)}
              />
            </label>
            <label>
              Novo valor
              <input
                className="tp-field"
                type="password"
                disabled={task.busy}
                maxLength={envValueLimit}
                autoComplete="new-password"
                value={value}
                onChange={(e) => setValue(e.target.value)}
              />
            </label>
            {envLimitReached && (
              <p className="text-sm text-muted-foreground">
                Limite de 40 variáveis atingido. Escolha uma chave existente para substituir.
              </p>
            )}
            <button
              type="submit"
              className={primary}
              disabled={task.busy || env.isPending || !!env.error || envLimitReached}
            >
              Salvar variável
            </button>
          </form>
        </Card>
      )}
      {tab === "logs" && <DeploymentLogs path={path} activeId={current?.id} />}
      {selectedTab === "logs" && !can("logs.read") && (
        <p role="status">Você não tem permissão para consultar os logs deste projeto.</p>
      )}
      {tab === "configuracoes" && (
        <Card title="Configurações do projeto">
          <p>Workflow · {project.workflowFile}</p>
          <form
            key={ifMatch}
            className="grid max-w-2xl gap-3"
            aria-busy={task.busy}
            onSubmit={(e) => {
              e.preventDefault();
              const data = new FormData(e.currentTarget);
              if (!can("project.write") || task.busy) return;
              setNotice("");
              void task.run(async () => {
                await write(
                  path,
                  {
                    name: data.get("name"),
                    branch: data.get("branch"),
                    internalPort: Number(data.get("internalPort")),
                    healthPath: data.get("healthPath"),
                  },
                  "PATCH",
                  { ifMatch },
                );
                setNotice("Configurações salvas.");
              });
            }}
          >
            {(["name", "branch", "internalPort", "healthPath"] as const).map((k, i) => (
              <label key={k}>
                {["Nome", "Branch", "Porta interna", "Caminho do healthcheck"][i]}
                <input
                  className="tp-field"
                  type={k === "internalPort" ? "number" : "text"}
                  min={k === "internalPort" ? 1 : undefined}
                  max={k === "internalPort" ? 65535 : undefined}
                  step={k === "internalPort" ? 1 : undefined}
                  maxLength={
                    k === "name" ? 100 : k === "branch" || k === "healthPath" ? 128 : undefined
                  }
                  minLength={k === "name" ? 2 : undefined}
                  pattern={k === "healthPath" ? healthPathPattern : undefined}
                  title={
                    k === "healthPath"
                      ? "Informe um caminho como /health ou /api/status."
                      : undefined
                  }
                  name={k}
                  required
                  readOnly={!can("project.write")}
                  disabled={task.busy}
                  defaultValue={project[k]}
                />
              </label>
            ))}
            {can("project.write") && (
              <button type="submit" className={primary} disabled={task.busy}>
                Salvar configurações
              </button>
            )}
          </form>
          {can("project.delete") && (
            <button
              className={secondary + " text-destructive"}
              disabled={pending || task.busy || !!confirm || !enabled}
              onClick={() =>
                ask("Excluir o projeto e remover o contêiner da VPS?", path, { remove: true })
              }
            >
              Excluir projeto
            </button>
          )}
        </Card>
      )}
    </>
  );
}
