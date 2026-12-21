import { useEffect, useState } from "react";
import { Outlet, createFileRoute, useLocation } from "@tanstack/react-router";
import { Shell, Btn, Card, LoadingRows } from "@/components/tp/ui";
import { DraftProvider } from "@/components/tp/project-draft";
import { PanelContext, type Team, type Me, type Page, useResource, message } from "@/api/live";
import { ApiError } from "@/api/http-client";

export const Route = createFileRoute("/_app")({ component: AppLayout });
function AppLayout() {
  const { pathname, search } = useLocation();
  const me = useResource<Me>("auth/me", true, 30000);
  const teams = useResource<Page<Team>>("teams?limit=100", !!me.data?.user.admin, 30000);
  const [selected, setSelected] = useState("");
  const error = me.error || teams.error;
  const expired = error instanceof ApiError && error.status === 401;
  useEffect(() => {
    if (expired) window.location.replace("/");
  }, [expired]);
  useEffect(() => {
    const verify = (event: PageTransitionEvent) => {
      if (event.persisted) window.location.reload();
    };
    window.addEventListener("pageshow", verify);
    return () => window.removeEventListener("pageshow", verify);
  }, []);
  if (error)
    return (
      <main className="mx-auto max-w-md p-8">
        <Card>
          {message(error)}
          <Btn to="/">Ir para o login</Btn>
        </Card>
      </main>
    );
  if (!me.data || teams.isLoading)
    return (
      <main className="mx-auto max-w-7xl p-5 md:p-10">
        <LoadingRows label="Verificando sessão" />
      </main>
    );
  const options = me.data.user.admin ? (teams.data?.items ?? []) : me.data.teams;
  const selectionKey = "teraploy-team-" + me.data.user.id;
  const team =
    options.find((x) => x.id === (selected || sessionStorage.getItem(selectionKey))) ?? options[0];
  const admin = me.data.user.admin;
  const can = (right: string) => admin || !!team?.capabilities?.includes(right);
  const page = pathname.replace(/\/$/, "");
  const creating = ["/projetos/novo", "/projetos/variaveis-iniciais"].includes(page);
  return (
    <PanelContext.Provider value={{ me: me.data, team, can }}>
      <Shell>
        {page !== "/administracao" && (
          <div className="flex flex-wrap items-center gap-3 text-sm">
            <label htmlFor="current-team">Equipe</label>
            {options.length ? (
              <select
                id="current-team"
                className="tp-field max-w-xs"
                value={team?.id}
                onChange={(e) => {
                  sessionStorage.setItem(selectionKey, e.target.value);
                  setSelected(e.target.value);
                  if (pathname.startsWith("/projetos/atividade/"))
                    window.location.replace("/projetos");
                }}
              >
                {options.map((t) => (
                  <option key={t.id} value={t.id}>
                    {t.name}
                  </option>
                ))}
              </select>
            ) : admin ? (
              <Btn to="/administracao">Criar equipe</Btn>
            ) : (
              "Nenhuma equipe vinculada"
            )}
          </div>
        )}
        <div className="space-y-5" key={JSON.stringify([me.data.user.id, team?.id])}>
          {creating ? (
            <DraftProvider
              repoId={"repo" in search && search.repo != null ? String(search.repo) : ""}
            >
              <Outlet />
            </DraftProvider>
          ) : (
            <Outlet />
          )}
        </div>
      </Shell>
    </PanelContext.Provider>
  );
}
