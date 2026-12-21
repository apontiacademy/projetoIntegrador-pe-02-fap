import type { components, paths } from "./schema";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState, useRef, createContext, useContext } from "react";
import { createHttpClient, ApiError } from "./http-client";
import { z } from "zod";
import { toast } from "sonner";

export type Team = {
  id: string;
  name: string;
  role?: string;
  leader?: boolean;
  capabilities?: string[];
  canDelegate?: string[];
};
export type Me = paths["/auth/me"]["get"]["responses"][200]["content"]["application/json"];
export type Page<T> = { items: T[]; nextCursor: string | null };
export type Repo = components["schemas"]["Repository"];
export type Op = components["schemas"]["Operation"];
export type Project = components["schemas"]["Project"] & {
  capabilities: string[];
  activeDeployment?: Op | null;
};
export const PanelContext = createContext<{
  me: Me;
  team: Team | undefined;
  can: (right: string) => boolean;
}>(null!);
export function usePanel() {
  return useContext(PanelContext);
}
export const primary =
  "tp-button bg-primary text-primary-foreground hover:bg-primary/90 disabled:opacity-50";
export const secondary = "tp-button border border-input bg-card text-foreground hover:bg-muted";

const client = createHttpClient(() => {});
let context: Promise<void> | undefined;
function csrf() {
  return (context ??= client
    .request("auth/context", (x) => z.object({ csrfToken: z.string() }).parse(x))
    .then((x) => client.setCsrfToken(x.csrfToken))
    .finally(() => {
      context = undefined;
    }));
}
export function read<T>(path: string, signal?: AbortSignal) {
  return client.request(path, (x) => x as T, signal ? { signal } : {});
}
export async function write<T = unknown>(
  path: string,
  body: unknown = {},
  method: "POST" | "PATCH" | "PUT" | "DELETE" = "POST",
  options: { ifMatch?: string; idempotencyKey?: string } = {},
) {
  await csrf();
  return client.request(path, (x) => x as T, { method, body, ...options });
}
export function useResource<T>(path: string, enabled = true, interval = 0, cacheScope?: string) {
  return useQuery({
    queryKey: cacheScope ? ["private", path, cacheScope] : ["private", path],
    queryFn: () => read<T>(path),
    retry: false,
    enabled: typeof window !== "undefined" && enabled,
    refetchInterval: interval || false,
    staleTime: cacheScope ? 15_000 : 0,
    gcTime: cacheScope ? 60_000 : 0,
  });
}

export function usePanelResource<T>(path: string, enabled = true, interval = 0) {
  const { me, team } = usePanel();
  return useResource<T>(path, enabled, interval, JSON.stringify([me.user.id, me.user.admin, team]));
}
export function message(e: unknown) {
  return e instanceof ApiError
    ? e.message + (e.requestId ? " · " + e.requestId : "")
    : "Não foi possível comunicar com a API. Verifique a conexão.";
}
export function useTask(notifyErrors = false) {
  const cache = useQueryClient();
  const inFlight = useRef(false);
  const [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  async function run(job: () => Promise<unknown>) {
    if (inFlight.current) return;
    inFlight.current = true;
    setBusy(true);
    setError("");
    try {
      await job();
      await cache.invalidateQueries({ queryKey: ["private"] });
    } catch (e) {
      if (notifyErrors) {
        toast.error("Não foi possível concluir a ação", {
          description: e instanceof ApiError ? e.message : message(e),
        });
      } else {
        setError(message(e));
      }
      if (e instanceof ApiError) {
        if (e.status === 401 && e.code !== "INVALID_CREDENTIALS") {
          cache.clear();
          if (location.pathname !== "/") window.location.replace("/");
        } else if (e.status === 403 || e.status === 404 || e.status === 412) {
          await cache.invalidateQueries({ queryKey: ["private"] });
        }
      }
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  }
  return { busy, error, run };
}
export const oauthProviders = {
  github: { name: "GitHub", origin: "https://github.com" },
  gitlab: { name: "GitLab", origin: "https://gitlab.com" },
} as const;

export type OAuthProvider = keyof typeof oauthProviders;

export function oauth<Provider extends OAuthProvider>(
  provider: Provider,
  body: paths[`/${Provider}/start`]["post"]["requestBody"]["content"]["application/json"],
) {
  return write<{ url: string }>(provider + "/start", body).then(({ url }) => {
    if (new URL(url).origin !== oauthProviders[provider].origin) throw Error();
    window.location.assign(url);
  });
}
export async function signOut() {
  try {
    await write("auth/logout");
    window.location.replace("/");
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) window.location.replace("/");
    else toast.error("Não foi possível sair da conta", { description: message(e) });
  }
}
export const phaseName = (op?: Op | null) =>
  op
    ? ((
        {
          SUCCEEDED: "Publicada",
          FAILED: "Falhou",
          QUEUED: "Na fila",
          RUNNING: "Em execução",
          RECONCILING: "Verificando resultado",
        } as Record<string, string>
      )[op.status] ?? op.status)
    : "Sem deploy";
