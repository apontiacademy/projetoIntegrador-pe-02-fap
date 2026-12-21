import { useState } from "react";
import { Ellipsis } from "lucide-react";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useQuery } from "@tanstack/react-query";
import { useConfirmation } from "@/hooks/useConfirmation";
import { toast } from "sonner";
import { Link, useLocation } from "@tanstack/react-router";
import { useNavigationTrail } from "@/hooks/useNavigationTrail";
import { Actions, Title, Card, Btn, LoadingRows } from "./ui";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import {
  message,
  write,
  primary,
  secondary,
  usePanel,
  usePanelResource,
  read,
  useTask,
  type Page,
} from "@/api/live";
type User = { id: string; email: string; admin: boolean; active: boolean };
type Member = {
  id: string;
  role: string;
  leader: boolean;
  user: User;
  capabilities: string[];
  delegation: string[];
};
type Invitation = {
  id: string;
  email: string;
  teamId: string;
  createdAt: string;
  revokedAt?: string;
  consumedAt?: string;
  expiresAt: string;
};
const rights: Record<string, string> = {
  "project.write": "Criar e editar projetos",
  "deploy.run": "Fazer deploy",
  "deploy.rollback": "Restaurar versão",
  "secrets.write": "Alterar variáveis",
  "logs.read": "Ler logs",
  "project.delete": "Excluir projeto",
  "audit.read": "Consultar auditoria",
};
const destructive =
  "tp-button border border-destructive/50 text-destructive hover:bg-destructive/10";

export function Administration() {
  const requestConfirmation = useConfirmation();
  const { me } = usePanel(),
    task = useTask(true);
  const users = usePanelResource<Page<User>>("admin/users?limit=100", me.user.admin);
  const [reset, setReset] = useState("");
  const [creating, setCreating] = useState(false);
  if (!me.user.admin) return <Card>Acesso restrito à administração.</Card>;
  return (
    <>
      <Title caption="Gerencie equipes e acessos da plataforma.">Administração</Title>
      <Actions>
        <Btn to="/equipe">Equipe</Btn>
        <Btn to="/equipe/aprovacoes">Solicitações</Btn>
        <Btn to="/equipe/convites">Convites</Btn>
      </Actions>
      <Card title="Nova equipe">
        <form
          className="max-w-lg space-y-3"
          aria-busy={creating}
          onSubmit={(e) => {
            e.preventDefault();
            const form = e.currentTarget;
            const name = String(new FormData(form).get("name") ?? "").trim();
            if (name.length < 2 || task.busy) return;
            setCreating(true);
            void task
              .run(async () => {
                await write("teams", { name });
                form.reset();
              })
              .finally(() => setCreating(false));
          }}
        >
          <label className="grid gap-2 text-sm">
            Nome da equipe
            <input
              className="tp-field"
              required
              minLength={2}
              maxLength={100}
              pattern=".*\S.*\S.*"
              name="name"
              disabled={task.busy}
            />
          </label>
          <button type="submit" className={primary} disabled={task.busy}>
            {creating ? "Criando equipe…" : "Criar equipe"}
          </button>
        </form>
      </Card>

      {reset && (
        <Card title="Redefinição de senha">
          {reset.startsWith("http") ? (
            <p>
              Envie este link em canal privado. <code className="break-all">{reset}</code>
            </p>
          ) : (
            <p role="status">{reset}</p>
          )}
          <button type="button" onClick={() => setReset("")} className={secondary}>
            Ocultar link
          </button>
        </Card>
      )}
      <Card title="Contas">
        {users.isLoading && <LoadingRows label="Carregando contas" />}
        {users.error && <p role="alert">{message(users.error)}</p>}
        {!users.error && users.data?.items.length === 0 && <p>Nenhuma conta encontrada.</p>}
        {!users.error && !!users.data?.items.length && (
          <div className="hidden grid-cols-[minmax(0,1fr)_9rem_6rem_4rem] gap-4 border-b border-border pb-2 text-sm text-muted-foreground lg:grid">
            <span>E-mail</span>
            <span>Perfil</span>
            <span>Status</span>
            <span className="text-right">Ações</span>
          </div>
        )}
        {!users.error &&
          users.data?.items.map((u) => (
            <div
              key={u.id}
              className="grid grid-cols-[minmax(0,1fr)_auto_auto] items-center gap-x-3 gap-y-1 border-b border-border py-2 last:border-b-0 lg:grid-cols-[minmax(0,1fr)_9rem_6rem_4rem] lg:gap-4"
            >
              <div className="col-span-2 min-w-0 lg:col-span-1">
                <p className="wrap-anywhere font-medium">{u.email}</p>
                {u.id === me.user.id && <p className="text-xs text-muted-foreground">Sua conta</p>}
              </div>
              <p className="text-sm text-muted-foreground">
                <span className="sr-only">Perfil </span>
                {u.admin ? "Administrador" : "Membro"}
              </p>
              <p className="flex items-center gap-2 text-sm text-muted-foreground">
                <span
                  aria-hidden
                  className={`size-1.5 rounded-full bg-current ${u.active ? "text-status-indicator-ok" : ""}`}
                />
                {u.active ? "Ativa" : "Inativa"}
              </p>
              {u.id !== me.user.id && (
                <div className="col-start-3 row-span-2 row-start-1 justify-self-end lg:col-start-4 lg:row-span-1">
                  <DropdownMenu modal={false}>
                    <DropdownMenuTrigger asChild>
                      <button
                        type="button"
                        className="grid size-11 place-items-center rounded-md text-muted-foreground hover:bg-muted hover:text-foreground focus-visible:outline-2 focus-visible:outline-ring"
                        aria-label={`Ações de ${u.email}`}
                        disabled={task.busy}
                      >
                        <Ellipsis className="size-5" aria-hidden />
                      </button>
                    </DropdownMenuTrigger>
                    <DropdownMenuContent align="end" className="w-52">
                      {(["active", "admin"] as const).map((k) => (
                        <DropdownMenuItem
                          key={k}
                          disabled={task.busy}
                          className={u[k] ? "text-destructive" : undefined}
                          onSelect={() => {
                            requestConfirmation({
                              title: "Alterar conta?",
                              description: u.email,
                              label: "Confirmar alteração",
                              destructive: u[k],
                              action: () =>
                                void task.run(() =>
                                  write("admin/users/" + u.id, { [k]: !u[k] }, "PATCH"),
                                ),
                            });
                          }}
                        >
                          {k === "admin"
                            ? u.admin
                              ? "Remover ADMIN"
                              : "Tornar ADMIN"
                            : u.active
                              ? "Desativar"
                              : "Reativar"}
                        </DropdownMenuItem>
                      ))}
                      <DropdownMenuSeparator />
                      <DropdownMenuItem
                        disabled={task.busy || !u.active}
                        onSelect={() =>
                          task.run(async () => {
                            setReset("");
                            const { token } = await write<{ token?: string }>(
                              "admin/users/" + u.id + "/password-reset",
                            );
                            setReset(
                              token
                                ? location.origin + "/redefinir-senha#token=" + token
                                : "Não foi possível obter o link de redefinição.",
                            );
                          })
                        }
                      >
                        Redefinir senha
                      </DropdownMenuItem>
                    </DropdownMenuContent>
                  </DropdownMenu>
                </div>
              )}
            </div>
          ))}
      </Card>
    </>
  );
}
export function Invitations() {
  const [sortBy, setSortBy] = useState("date");
  const [descending, setDescending] = useState(true);
  const [statusFilter, setStatusFilter] = useState("");
  const [emailFilter, setEmailFilter] = useState("");
  const [showRevoked, setShowRevoked] = useState(false);
  const { me, team } = usePanel(),
    task = useTask(true);
  const { data, error, isLoading } = useQuery({
    queryKey: ["private", "all-invitations", me.user.id],
    enabled: typeof window !== "undefined" && me.user.admin && !!team,
    retry: false,
    queryFn: async ({ signal }) => {
      const items: Invitation[] = [];
      const seen = new Set<string>();
      let cursor: string | undefined;
      do {
        signal.throwIfAborted();
        const page = await read<Page<Invitation>>(
          "admin/invitations?limit=100" + (cursor ? "&cursor=" + encodeURIComponent(cursor) : ""),
        );
        items.push(...page.items);
        cursor = page.nextCursor ?? undefined;
        if (cursor) {
          if (seen.has(cursor)) throw new Error("Cursor de convites repetido");
          seen.add(cursor);
        }
      } while (cursor);
      return items;
    },
  });
  const [link, setLink] = useState("");
  const [creating, setCreating] = useState(false);
  const [confirmation, setConfirmation] = useState<{
    email: string;
    revoke?: boolean;
    action: () => void;
  } | null>(null);
  if (!me.user.admin) return <Card>Acesso restrito à administração.</Card>;
  if (!team) return <Card>Selecione uma equipe para gerenciar os convites.</Card>;
  function statusOf(invite: Invitation) {
    if (invite.consumedAt) return "Aceito";
    if (invite.revokedAt) return "Revogado";
    return Date.parse(invite.expiresAt) <= Date.now() ? "Expirado" : "Pendente";
  }
  function hourOf(invite: Invitation) {
    const date = new Date(invite.createdAt);
    return date.getHours() * 60 + date.getMinutes();
  }
  const invitations = (data ?? [])
    .filter(
      (item) =>
        item.teamId === team.id &&
        (showRevoked || !item.revokedAt) &&
        item.email.toLowerCase().includes(emailFilter.trim().toLowerCase()) &&
        (!statusFilter || statusOf(item) === statusFilter),
    )
    .sort((a, b) => {
      const byDate = Date.parse(a.createdAt) - Date.parse(b.createdAt);
      const order =
        sortBy === "email"
          ? a.email.localeCompare(b.email, "pt-BR")
          : sortBy === "status"
            ? statusOf(a).localeCompare(statusOf(b), "pt-BR")
            : sortBy === "hour"
              ? hourOf(a) - hourOf(b)
              : byDate;
      return order * (descending ? -1 : 1) || -byDate;
    });
  return (
    <>
      <Title caption={team.name}>Convites</Title>
      <Card title="Convidar integrante">
        <form
          className="max-w-lg space-y-3"
          aria-busy={creating}
          onSubmit={(e) => {
            e.preventDefault();
            const form = e.currentTarget;
            const input = Object.fromEntries(new FormData(form));
            if (task.busy) return;
            setConfirmation({
              email: String(input["email"]),
              action: () => {
                setCreating(true);
                void task
                  .run(async () => {
                    const r = await write<{ link?: string }>("admin/invitations", {
                      teamId: team.id,
                      ...input,
                    });
                    setLink(r.link ?? "");
                    if (r.link) {
                      toast.warning("Convite criado", {
                        description:
                          "O envio por e-mail não foi confirmado. Use o link no formulário.",
                      });
                    } else {
                      toast.success("Convite enviado por e-mail");
                    }
                    form.reset();
                  })
                  .finally(() => setCreating(false));
              },
            });
          }}
        >
          <label className="grid gap-2 text-sm">
            E-mail do convidado
            <input
              className="tp-field"
              name="email"
              type="email"
              maxLength={254}
              autoComplete="off"
              required
              disabled={task.busy}
            />
          </label>
          <label className="grid max-w-64 gap-2 text-sm">
            Perfil
            <select className="tp-field" name="role" disabled={task.busy}>
              <option value="VIEWER">Viewer</option>
              <option value="DEVELOPER">Developer</option>
            </select>
          </label>
          <button type="submit" className={primary} disabled={task.busy}>
            {creating ? "Enviando convite…" : "Enviar convite"}
          </button>
        </form>
        {link && (
          <div className="space-y-3 rounded-md border border-primary/30 bg-primary/5 p-3">
            <p role="status">
              Compartilhe este link em um canal privado. <code className="break-all">{link}</code>
            </p>
          </div>
        )}
      </Card>

      <Card title="Convites da equipe">
        <div className="grid max-w-4xl gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <label className="grid gap-1 text-sm">
            Filtrar e-mail
            <input
              className="tp-field"
              type="search"
              value={emailFilter}
              onChange={(e) => setEmailFilter(e.target.value)}
              placeholder="Buscar e-mail"
            />
          </label>
          <label className="grid gap-1 text-sm">
            Filtrar status
            <select
              className="tp-field"
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value);
                if (e.target.value === "Revogado") setShowRevoked(true);
              }}
            >
              <option value="">Todos</option>
              <option>Aceito</option>
              <option>Pendente</option>
              <option>Expirado</option>
              <option>Revogado</option>
            </select>
          </label>
          <label className="grid gap-1 text-sm">
            Ordenar por
            <select className="tp-field" value={sortBy} onChange={(e) => setSortBy(e.target.value)}>
              <option value="date">Data</option>
              <option value="hour">Hora</option>
              <option value="email">E-mail</option>
              <option value="status">Status</option>
            </select>
          </label>
          <label className="grid gap-1 text-sm">
            Ordem
            <select
              className="tp-field"
              value={descending ? "desc" : "asc"}
              onChange={(e) => setDescending(e.target.value === "desc")}
            >
              <option value="desc">Decrescente</option>
              <option value="asc">Crescente</option>
            </select>
          </label>
        </div>
        <label className="flex items-center gap-2 text-sm text-muted-foreground">
          <input
            type="checkbox"
            checked={showRevoked}
            onChange={(event) => setShowRevoked(event.target.checked)}
          />
          Mostrar revogados
        </label>
        {error && <p role="alert">{message(error)}</p>}
        {isLoading && <LoadingRows label="Carregando convites" />}
        {!error && invitations?.length === 0 && <p>Nenhum convite desta equipe nesta página.</p>}
        {!error && !!invitations?.length && (
          <div className="hidden grid-cols-[minmax(0,1fr)_7rem_7rem_5rem_9rem] gap-3 border-b border-border pb-2 text-sm text-muted-foreground lg:grid">
            <span>E-mail</span>
            <span>Status</span>
            <span>Data de emissão</span>
            <span>Hora</span>
            <span>Ações</span>
          </div>
        )}
        {!error &&
          invitations?.map((i) => {
            const status = statusOf(i);
            return (
              <div
                className="grid items-center gap-3 border-b border-border py-3 last:border-b-0 lg:grid-cols-[minmax(0,1fr)_7rem_7rem_5rem_9rem]"
                key={i.id}
              >
                <p className="min-w-0 wrap-anywhere font-medium">{i.email}</p>
                <p className="flex items-center gap-2 text-sm text-muted-foreground">
                  <span
                    aria-hidden
                    className={`size-1.5 shrink-0 rounded-full bg-current ${
                      status === "Aceito"
                        ? "text-status-indicator-ok"
                        : status === "Revogado"
                          ? "text-status-indicator-bad"
                          : "text-muted-foreground"
                    }`}
                  />
                  {status}
                </p>
                <p className="text-sm text-muted-foreground">
                  <span className="lg:sr-only">Data de emissão </span>
                  <time dateTime={i.createdAt}>
                    {new Date(i.createdAt).toLocaleString("pt-BR", {
                      dateStyle: "short",
                    })}
                  </time>
                </p>
                <p className="text-sm text-muted-foreground">
                  <span className="lg:sr-only">Hora </span>
                  <time dateTime={i.createdAt}>
                    {new Date(i.createdAt).toLocaleTimeString("pt-BR", { timeStyle: "short" })}
                  </time>
                </p>
                {status === "Pendente" && (
                  <button
                    type="button"
                    className={destructive}
                    disabled={task.busy}
                    aria-label={`Revogar convite de ${i.email}`}
                    onClick={() => {
                      setConfirmation({
                        email: i.email,
                        revoke: true,
                        action: () => {
                          void task.run(async () => {
                            await write("admin/invitations/" + i.id, {}, "DELETE");
                            setLink("");
                            toast.success("Convite revogado");
                          });
                        },
                      });
                    }}
                  >
                    Revogar convite
                  </button>
                )}
              </div>
            );
          })}
      </Card>
      <AlertDialog open={!!confirmation} onOpenChange={(open) => !open && setConfirmation(null)}>
        <AlertDialogContent className="w-[calc(100%-2rem)] max-w-md rounded-xl border-border">
          <AlertDialogTitle>
            {confirmation?.revoke ? "Revogar convite?" : "Enviar convite?"}
          </AlertDialogTitle>
          <AlertDialogDescription className="wrap-anywhere">
            {confirmation?.revoke
              ? "O link deixará de funcionar para "
              : "O link de convite será enviado para "}
            <strong className="text-foreground">{confirmation?.email}</strong>.
          </AlertDialogDescription>
          <AlertDialogFooter>
            <AlertDialogCancel>Cancelar</AlertDialogCancel>
            <AlertDialogAction
              className={
                confirmation?.revoke
                  ? "bg-destructive text-white hover:bg-destructive/90"
                  : undefined
              }
              onClick={() => confirmation?.action()}
            >
              {confirmation?.revoke ? "Revogar convite" : "Enviar convite"}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </>
  );
}
function Permissions({ member: m }: { member: Member }) {
  const requestConfirmation = useConfirmation();
  const { me, team } = usePanel(),
    task = useTask(true);
  const [role, select] = useState(m.role);
  const [leader, designate] = useState(m.leader);
  if (!team) return null;
  const path = "teams/" + team.id + "/members/" + m.id;
  const keys = Object.keys(rights).filter((k) =>
    me.user.admin
      ? leader || !["audit.read", "project.delete"].includes(k)
      : team.canDelegate?.includes(k),
  );
  return (
    <form
      className="max-w-lg space-y-3"
      aria-busy={task.busy}
      onSubmit={(e) => {
        e.preventDefault();
        const input = new FormData(e.currentTarget);
        void task.run(async () => {
          const capabilities = role === "DEVELOPER" ? input.getAll("right") : [];
          if (me.user.admin && m.leader && !leader)
            await write("admin/" + path, { leader: false, delegation: [] }, "PATCH");
          if (me.user.admin && leader && m.role !== "DEVELOPER")
            await write(path, { role, capabilities: [] }, "PUT");
          if (me.user.admin && leader)
            await write(
              "admin/" + path,
              { leader: true, delegation: input.getAll("delegate") },
              "PATCH",
            );
          await write(path, { role, capabilities }, "PUT");
        });
      }}
    >
      <label className="grid gap-2 text-sm">
        Perfil
        <select
          className="tp-field"
          value={role}
          disabled={task.busy}
          onChange={(e) => {
            select(e.target.value);
            if (e.target.value === "VIEWER") designate(false);
          }}
        >
          <option value="VIEWER">Viewer</option>
          <option value="DEVELOPER">Developer</option>
        </select>
      </label>
      {role === "DEVELOPER" && (
        <>
          {me.user.admin && (
            <label className="flex items-center gap-2 py-2">
              <input
                type="checkbox"
                className="size-4 accent-primary"
                checked={leader}
                disabled={task.busy}
                onChange={(e) => designate(e.target.checked)}
              />
              Líder de equipe
            </label>
          )}
          {keys.length > 0 && (
            <fieldset className="grid min-w-0 gap-3 sm:grid-cols-2" disabled={task.busy}>
              <legend className="mb-2 text-sm font-medium">Permissões do integrante</legend>
              {keys.map((k) => (
                <div key={k} className="min-w-0 rounded-md border border-border p-3">
                  <label className="flex items-start gap-2 text-sm">
                    <input
                      className="mt-0.5 size-4 shrink-0 accent-primary"
                      type="checkbox"
                      name="right"
                      value={k}
                      defaultChecked={m.capabilities.includes(k)}
                    />
                    {rights[k]}
                  </label>
                  {leader && me.user.admin && !["project.delete", "audit.read"].includes(k) && (
                    <label className="mt-2 flex items-start gap-2 text-sm text-muted-foreground">
                      <input
                        name="delegate"
                        aria-label={`Pode delegar: ${rights[k]}`}
                        className="mt-0.5 size-4 shrink-0 accent-primary"
                        value={k}
                        type="checkbox"
                        defaultChecked={m.delegation.includes(k)}
                      />
                      Pode delegar
                    </label>
                  )}
                </div>
              ))}
            </fieldset>
          )}
        </>
      )}

      {m.leader && (
        <p id={`member-remove-${m.id}`} className="text-sm text-muted-foreground">
          Para remover este integrante, retire a liderança e salve as permissões primeiro.
        </p>
      )}
      <Actions>
        <button type="submit" className={primary} disabled={task.busy}>
          {task.busy ? "Salvando…" : "Salvar permissões"}
        </button>
        <button
          type="button"
          className={destructive}
          disabled={task.busy || m.leader}
          aria-describedby={m.leader ? `member-remove-${m.id}` : undefined}
          onClick={() => {
            requestConfirmation({
              title: "Remover integrante?",
              description: `${m.user.email} perderá o vínculo com a equipe ${team.name}.`,
              label: "Remover integrante",
              destructive: true,
              action: () => void task.run(() => write(path, {}, "DELETE")),
            });
          }}
        >
          Remover da equipe
        </button>
      </Actions>
    </form>
  );
}
export function Members() {
  const { team, me } = usePanel();
  const { data, error, isLoading } = usePanelResource<Page<Member>>(
    "teams/" + team?.id + "/members?limit=100",
    !!team,
  );
  return (
    <>
      <Title caption={team?.name ?? "Selecione uma equipe"}>Equipe</Title>
      {me.user.admin && (
        <Actions>
          <Btn to="/equipe/convites" kind="primary">
            Convidar integrante
          </Btn>
          <Btn to="/equipe/aprovacoes">Solicitações</Btn>
        </Actions>
      )}
      {isLoading && <LoadingRows label="Carregando integrantes" />}
      {error && <p role="alert">{message(error)}</p>}
      {!team && <Card>Selecione uma equipe para consultar os integrantes.</Card>}
      {!error && data?.items.length === 0 && <Card>Nenhum integrante encontrado.</Card>}
      {!error &&
        data?.items.map((m) => (
          <Card key={m.id} title={m.leader ? "Líder" : m.role}>
            <p className="wrap-anywhere">{m.user.email}</p>
            {m.user.active === false && (
              <p className="text-sm text-muted-foreground">Conta inativa</p>
            )}
            {(me.user.admin ||
              (team?.leader &&
                !m.leader &&
                !m.user.admin &&
                m.capabilities.every((right) => team.canDelegate?.includes(right)))) &&
            m.id !== me.user.id &&
            m.user.active !== false ? (
              <details>
                <summary className="cursor-pointer text-primary">Editar permissões</summary>
                <Permissions key={JSON.stringify(m)} member={m} />
              </details>
            ) : (
              <p>
                {m.capabilities.map((c) => rights[c]).join(" · ") || "Sem permissões adicionais"}
              </p>
            )}
          </Card>
        ))}
    </>
  );
}
export function Audit() {
  const { me, team, can } = usePanel();
  const navigationTrail = useNavigationTrail();
  const search = new URLSearchParams(useLocation({ select: (location) => location.searchStr }));
  const cursor = search.get("cursor") ?? "";
  const selected = search.get("evento");
  const { data, error, isLoading } = usePanelResource<
    Page<{
      id: string;
      action: string;
      createdAt: string;
      actorId: string;
      result: string;
      targetId: string;
      deployId?: string;
      requestId: string;
    }>
  >(
    "audit?limit=30" +
      (me.user.admin ? "" : "&teamId=" + team?.id) +
      (cursor ? "&cursor=" + encodeURIComponent(cursor) : ""),
    can("audit.read"),
  );
  return (
    <>
      <Title>Auditoria</Title>
      {!can("audit.read") && "Sem permissão de auditoria."}
      {isLoading && <LoadingRows label="Carregando registros de auditoria" />}
      {error && <p role="alert">{message(error)}</p>}
      {!error && data?.items.length === 0 && <Card>Nenhum registro de auditoria encontrado.</Card>}
      {!error &&
        data?.items.map((ev) => (
          <Card key={ev.id}>
            <strong>
              {ev.action} · {ev.result}
            </strong>
            <p>{new Date(ev.createdAt).toLocaleString("pt-BR")}</p>
            <Link
              className={secondary}
              to="/auditoria"
              search={{ evento: ev.id, cursor: cursor || undefined }}
              hash={ev.id}
              state={{ navigationTrail }}
            >
              Abrir registro
            </Link>
            {ev.id === selected && (
              <div id={ev.id} className="wrap-anywhere rounded-md border border-border p-3 text-sm">
                Ator {ev.actorId} · Alvo {ev.targetId} · Requisição {ev.requestId}
                {ev.deployId && <p>Operação {ev.deployId}</p>}
              </div>
            )}
          </Card>
        ))}
      {cursor && (
        <Link className={secondary} to="/auditoria" search={{}} state={{ navigationTrail }}>
          Mais recentes
        </Link>
      )}
      {!error && data?.nextCursor && (
        <Link
          className={secondary}
          to="/auditoria"
          search={{ cursor: data.nextCursor }}
          state={{ navigationTrail }}
        >
          Anteriores
        </Link>
      )}
    </>
  );
}
