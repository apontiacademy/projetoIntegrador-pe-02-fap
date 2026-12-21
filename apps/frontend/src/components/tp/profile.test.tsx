import { PanelContext } from "@/api/live";
import { act, cleanup, renderHook } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, expect, it } from "vitest";
import { saveProfileName, useProfileName } from "./profile";

const user = {
  id: "perfil-teste",
  email: "colaborador@example.com",
  displayName: "Nome do GitHub",
  admin: false,
};

afterEach(() => {
  cleanup();
  sessionStorage.removeItem("display-" + user.id);
});

it("exibe o nome do GitHub e preserva o nome escolhido na sessão", () => {
  const { result } = renderHook(useProfileName, {
    wrapper: ({ children }: { children: ReactNode }) => (
      <PanelContext.Provider
        value={{
          me: { user, teams: [], capabilities: [], workerEnabled: false },
          team: undefined,
          can: () => false,
        }}
      >
        {children}
      </PanelContext.Provider>
    ),
  });

  expect(result.current).toBe("Nome do GitHub");
  act(() => saveProfileName("Nome escolhido", user.id));
  expect(result.current).toBe("Nome escolhido");
});
