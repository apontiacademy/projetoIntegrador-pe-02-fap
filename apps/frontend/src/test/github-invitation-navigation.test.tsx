import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  RouterProvider,
  createMemoryHistory,
  createRootRoute,
  createRoute,
  createRouter,
} from "@tanstack/react-router";
import { afterEach, expect, it, vi } from "vitest";
import { oauth, write } from "@/api/live";
import { Route as LoginRoute } from "@/routes/index";

vi.mock("@/api/live", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/live")>()),
  oauth: vi.fn(),
  write: vi.fn(),
}));

afterEach(() => {
  cleanup();
  window.history.replaceState(null, "", "/");
  vi.resetAllMocks();
});

it.each([
  [true, "/conta/vinculada"],
  [false, "/projetos"],
] as const)(
  "encaminha após o 2FA com convite GitHub igual a %s",
  async (githubInvitation, target) => {
    const callback = "/?code=test-code&state=test-state";
    window.history.replaceState(null, "", callback);
    vi.mocked(write)
      .mockResolvedValueOnce({
        step: "mfa",
        challenge: "test-challenge",
        setupRequired: true,
        githubInvitation,
      })
      .mockResolvedValueOnce({
        otpauthUri: "otpauth://totp/Teraploy?secret=JBSWY3DPEHPK3PXP",
      })
      .mockResolvedValueOnce({
        step: "authenticated",
        recoveryCodes: ["recovery-code"],
      });

    const component = LoginRoute.options.component;
    if (!component) throw new Error("A rota de login precisa de um componente.");
    const root = createRootRoute();
    const login = createRoute({
      getParentRoute: () => root,
      path: "/",
      component,
    });
    const account = createRoute({ getParentRoute: () => root, path: "/conta/vinculada" });
    const projects = createRoute({ getParentRoute: () => root, path: "/projetos" });
    const router = createRouter({
      routeTree: root.addChildren([login, account, projects]),
      history: createMemoryHistory({ initialEntries: [callback] }),
    });
    render(
      <QueryClientProvider client={new QueryClient()}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );

    const input = await screen.findByLabelText("Código de seis dígitos");
    expect(screen.queryByRole("link", { name: "Guardei os códigos" })).not.toBeInTheDocument();
    expect(oauth).not.toHaveBeenCalled();
    fireEvent.change(input, { target: { value: "123456" } });
    fireEvent.click(screen.getByRole("button", { name: "Confirmar acesso" }));

    expect(await screen.findByRole("link", { name: "Guardei os códigos" })).toHaveAttribute(
      "href",
      target,
    );
    expect(write).toHaveBeenLastCalledWith("auth/mfa/confirm", {
      code: "123456",
      challenge: "test-challenge",
    });
    expect(oauth).not.toHaveBeenCalled();
  },
);
