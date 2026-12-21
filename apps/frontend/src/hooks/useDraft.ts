import { createContext, useContext, useState } from "react";
import type { EnvEntry } from "@/lib/dotenv";

import { usePanel, useResource, type Page, type Repo } from "@/api/live";
function useSources() {
  const { team, can } = usePanel();
  const result = useResource<Page<Repo>>(
    "github/repositories?teamId=" + team?.id,
    !!team && can("project.write"),
  );
  return {
    sources: (result.error ? [] : (result.data?.items ?? [])).map((r) => ({
      id: String(r.id),
      name: r.fullName,
      workflow: r.workflowFile,
      branches: r.branches,
    })),
    sourceError: result.error,
    sourcesLoading: result.isPending,
  };
}
export function useDraftState(repoId: string) {
  const repositories = useSources();
  const initial = repositories.sources.find((r) => r.id === repoId);
  const [draft, setDraft] = useState({
    name: "",
    repo: initial?.name ?? "",
    branch: "",
    workflow: initial?.workflow ?? "",
    port: "8080",
    health: "/health",
  });
  const [picked, select] = useState(false);
  if (!picked && initial) {
    select(true);
    setDraft({ ...draft, repo: initial.name, workflow: initial.workflow });
  }
  const [env, setEnv] = useState<EnvEntry[]>([]);
  return { draft, setDraft, env, setEnv, ...repositories };
}
export const DraftContext = createContext<ReturnType<typeof useDraftState> | null>(null);

export function useDraft() {
  const state = useContext(DraftContext);
  if (!state) throw Error("Cadastro de projeto indisponível.");
  return state;
}
