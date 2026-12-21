import type { ReactNode } from "react";
import { DraftContext, useDraftState } from "@/hooks/useDraft";

export function DraftProvider({ children, repoId }: { children: ReactNode; repoId: string }) {
  const state = useDraftState(repoId);
  return <DraftContext.Provider value={state}>{children}</DraftContext.Provider>;
}
