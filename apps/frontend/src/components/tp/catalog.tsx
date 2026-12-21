import type { components } from "@/api/schema";
import { useState } from "react";
import { Btn, Card, Title, Actions, Badge, LoadingRows } from "./ui";
import {
  message,
  primary,
  secondary,
  usePanel,
  usePanelResource,
  useResource,
  useTask,
  write,
  type Page,
  type Repo,
} from "@/api/live";
import { SourcePicker } from "./source-picker";
import { workflowFilePattern } from "@/lib/project-fields";

type Entry = components["schemas"]["GitHubEntry"];
type RequestRow = components["schemas"]["GitHubRequest"];
function Submission({ repo }: { repo: Entry }) {
  const { team } = usePanel();
  const [page, setPage] = useState(1),
    [branch, setBranch] = useState(repo.branch);
  const { data, error, isPending } = useResource<{ items: string[]; more: boolean }>(
    "github/catalog/" + repo.id + "/branches?page=" + page,
  );
  const task = useTask(true);
  const [sent, setSent] = useState(false);
  if (sent)
    return <p role="status">Solicitação enviada. Acompanhe os repositórios aprovados da equipe.</p>;
  return (
    <form
      id={"repo-request-" + repo.id}
      className="max-w-xl space-y-3"
      aria-busy={task.busy}
      onSubmit={(e) => {
        e.preventDefault();
        if (!team || !branch || !data || task.busy) return;
        const workflowFile = new FormData(e.currentTarget).get("workflowFile");
        void task.run(async () => {
          await write("github/requests", {
            teamId: team.id,
            repositoryId: repo.id,
            branch,
            workflowFile,
          });
          setSent(true);
        });
      }}
    >
      <SourcePicker
        label="Branch para aprovação"
        placeholder="Selecione a branch"
        value={branch}
        disabled={task.busy || !data}
        options={(data?.items ?? []).map((name) => ({ name }))}
        onSelect={setBranch}
      />
      {page > 1 && (
        <button
          type="button"
          disabled={task.busy || isPending}
          className={secondary}
          onClick={() => setPage(page - 1)}
        >
          Branches anteriores
        </button>
      )}
      {data?.more && (
        <button
          type="button"
          disabled={task.busy}
          className={secondary}
          onClick={() => setPage(page + 1)}
        >
          Mais branches
        </button>
      )}
      <label>
        Workflow em .github/workflows
        <input
          className="tp-field"
          name="workflowFile"
          required
          maxLength={101}
          pattern={workflowFilePattern}
          title="Informe apenas o nome do arquivo .yml ou .yaml, como deploy.yml."
          disabled={task.busy}
          defaultValue="deploy.yml"
        />
      </label>
      {isPending && <p role="status">Carregando branches…</p>}
      {error && <p role="alert">{message(error)}</p>}

      <button type="submit" className={primary} disabled={task.busy || !branch || !data || !team}>
        {task.busy ? "Enviando solicitação…" : "Solicitar habilitação para " + team?.name}
      </button>
    </form>
  );
}

import { useConfirmation } from "@/hooks/useConfirmation";

export function Catalog() {
  const requestConfirmation = useConfirmation();
  const { team, me, can } = usePanel();
  const [page, setPage] = useState(1),
    [filter, setFilter] = useState(""),
    [selected, pick] = useState(0);
  const { data, error, isLoading } = usePanelResource<{ items: Entry[]; more: boolean }>(
    "github/catalog?page=" + page,
  );
  const approved = usePanelResource<Page<Repo>>(
    "github/repositories?teamId=" + team?.id,
    !!team && can("project.write"),
  );
  const task = useTask(true);
  return (
    <>
      <Title caption="Sua lista é privada. Só o repositório solicitado é compartilhado com a administração.">
        Repositórios
      </Title>
      <Actions>
        <Btn to="/conta/vinculada">Gerenciar GitHub</Btn>
        {me.user.admin && <Btn to="/equipe/aprovacoes">Revisar solicitações</Btn>}
      </Actions>
      {team && can("project.write") && (
        <Card title={"Habilitados em " + team.name}>
          <p className="text-sm text-muted-foreground">
            Esta lista mostra as aprovações da equipe. Publicar exige acesso ativo ao repositório na
            sua conta GitHub.
          </p>
          {approved.error ? (
            <p role="alert">{message(approved.error)}</p>
          ) : approved.isLoading ? (
            <LoadingRows label="Carregando repositórios habilitados" />
          ) : approved.data?.items.length ? (
            approved.data.items.map((r) => (
              <div key={r.id} className="flex flex-wrap justify-between gap-2">
                <span>
                  {r.fullName} · {r.branches.join(", ")}
                </span>
                {can("project.write") && (
                  <a className={secondary} href={"/projetos/novo?repo=" + r.id}>
                    Usar neste projeto
                  </a>
                )}
                {me.user.admin && (
                  <button
                    type="button"
                    disabled={task.busy}
                    className={secondary + " text-destructive"}
                    aria-label={"Revogar acesso a " + r.fullName}
                    onClick={() => {
                      requestConfirmation({
                        title: "Revogar acesso ao repositório?",
                        description: `A equipe perderá o acesso a ${r.fullName}.`,
                        label: "Revogar acesso",
                        destructive: true,
                        action: () =>
                          void task.run(() =>
                            write("admin/teams/" + team.id + "/repos/" + r.id, {}, "DELETE"),
                          ),
                      });
                    }}
                  >
                    Revogar acesso
                  </button>
                )}
              </div>
            ))
          ) : (
            "Nenhum repositório habilitado."
          )}
        </Card>
      )}
      {!error && (
        <input
          className="tp-field"
          placeholder="Filtrar esta página por nome"
          aria-label="Filtrar repositórios"
          value={filter}
          onChange={(e) => setFilter(e.target.value)}
        />
      )}
      {error ? (
        <Card>
          <p role="alert">{message(error)}</p>
          <Btn to="/conta/vinculada" kind="primary">
            Conectar GitHub
          </Btn>
        </Card>
      ) : isLoading ? (
        <LoadingRows label="Carregando seu catálogo de repositórios" />
      ) : (
        <>
          {["Organizações", "Pessoais", "Colaborações"].map((group) => (
            <Card title={group} key={group}>
              {!data?.items.some(
                (r) => r.category === group && r.name.toLowerCase().includes(filter.toLowerCase()),
              ) && "Nenhum repositório nesta página."}
              {data?.items
                .filter(
                  (r) =>
                    r.category === group && r.name.toLowerCase().includes(filter.toLowerCase()),
                )
                .map((r) => (
                  <div key={r.id} className="space-y-3 border-b border-border pb-3">
                    <div className="flex flex-wrap justify-between gap-3 items-center">
                      <strong>{r.name}</strong>
                      {approved.data?.items.some((x) => x.id === r.id) ? (
                        <a className={secondary} href={"/projetos/novo?repo=" + r.id}>
                          Usar neste projeto
                        </a>
                      ) : !r.writable ? (
                        <Badge tone="warn">Somente leitura</Badge>
                      ) : (
                        team &&
                        can("project.write") && (
                          <button
                            type="button"
                            className={secondary}
                            aria-controls={selected === r.id ? "repo-request-" + r.id : undefined}
                            aria-expanded={selected === r.id}
                            onClick={() => pick(selected === r.id ? 0 : r.id)}
                          >
                            {selected === r.id ? "Fechar formulário" : "Solicitar habilitação"}
                          </button>
                        )
                      )}
                    </div>
                    {selected === r.id && <Submission repo={r} />}
                  </div>
                ))}
            </Card>
          ))}
          <Actions>
            <button className={secondary} disabled={page === 1} onClick={() => setPage(page - 1)}>
              Anterior
            </button>
            <button className={secondary} disabled={!data?.more} onClick={() => setPage(page + 1)}>
              Próxima
            </button>
          </Actions>
        </>
      )}
    </>
  );
}

export function Approvals() {
  const { me } = usePanel();
  const { data, error, isPending } = useResource<RequestRow[]>("github/requests", me.user.admin);
  const task = useTask(true);
  if (!me.user.admin) return <Card>Acesso restrito à administração.</Card>;
  return (
    <>
      <Title>Solicitações de acesso</Title>
      {isPending && <LoadingRows label="Carregando solicitações" />}
      {error && <p role="alert">{message(error)}</p>}

      {data?.length === 0 && <Card>Nenhuma solicitação pendente.</Card>}
      {data?.map((r) => (
        <Card key={r.id} title={r.teamName}>
          <strong>{r.fullName}</strong>
          <p>
            {r.branch} · {r.workflowFile} · {r.email}
          </p>
          <Actions>
            <button
              disabled={task.busy}
              className={primary}
              onClick={() => task.run(() => write("github/requests/" + r.id + "/approve"))}
            >
              Aprovar para esta equipe
            </button>
            <button
              type="button"
              className={secondary + " text-destructive"}
              disabled={task.busy}
              onClick={() => task.run(() => write("github/requests/" + r.id, {}, "DELETE"))}
            >
              Recusar
            </button>
          </Actions>
        </Card>
      ))}
    </>
  );
}
