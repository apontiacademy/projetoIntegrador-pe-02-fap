import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, it, expect, vi } from "vitest";
import type { ReactNode } from "react";
import { QueryClientProvider, QueryClient } from "@tanstack/react-query";
import { PanelContext, type Team } from "@/api/live";
import { Audit, Invitations, Members } from "./members";

const navigation = vi.hoisted(() => ({ href: "/equipe", searchStr: "", state: {} }));
vi.mock("@tanstack/react-router", () => ({
  useLocation: ({ select }: { select?: (location: typeof navigation) => unknown } = {}) =>
    select ? select(navigation) : navigation,
  Link: ({
    to,
    search,
    hash,
    children,
  }: {
    to: string;
    search?: Record<string, string | undefined>;
    hash?: string;
    children: ReactNode;
  }) => {
    const params = new URLSearchParams();
    for (const [key, value] of Object.entries(search ?? {})) if (value) params.set(key, value);
    return (
      <a href={to + (params.size ? "?" + params : "") + (hash ? "#" + hash : "")}>{children}</a>
    );
  },
}));
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  navigation.searchStr = "";
});

function renderPanel(role: string, child: ReactNode) {
  const team: Team = {
    id: "equipe",
    name: "Equipe",
    role,
    leader: role === "Líder",
    canDelegate: ["deploy.run"],
  };
  const me = {
    user: { admin: role === "ADMIN", id: "autor", email: "autor@example.test" },
    teams: [],
    workerEnabled: false,
    capabilities: [],
  };
  render(
    <QueryClientProvider client={new QueryClient()}>
      <PanelContext.Provider value={{ me, team, can: () => role === "ADMIN" }}>
        {child}
      </PanelContext.Provider>
    </QueryClientProvider>,
  );
}

async function open(
  role: string,
  capabilities: string[] = [],
  { leader = false, active = true } = {},
) {
  const member = {
    user: { email: "pessoa@example.test", admin: false, active },
    id: "pessoa",
    role: "DEVELOPER",
    leader,
    capabilities,
    delegation: [],
  };
  const fetch = vi
    .fn()
    .mockImplementation(() =>
      Promise.resolve(Response.json({ items: [member], nextCursor: null })),
    );
  vi.stubGlobal("fetch", fetch);
  renderPanel(role, <Members />);
  await screen.findByText("pessoa@example.test");
  expect(fetch.mock.calls[0]![0].pathname).toEqual("/api/v1/teams/equipe/members");
}

it("permite ao ADMIN convidar e editar capacidades operacionais", async () => {
  await open("ADMIN");
  expect(screen.getByText("Convidar integrante")).toBeTruthy();
  fireEvent.click(screen.getByText("Editar permissões"));
  expect(screen.getByLabelText("Alterar variáveis")).toBeTruthy();
  expect(screen.getByLabelText("Fazer deploy")).toBeTruthy();
});
it("limita um líder às capacidades delegáveis", async () => {
  await open("Líder");
  fireEvent.click(screen.getByText("Editar permissões"));
  expect(screen.getByLabelText("Fazer deploy")).toBeTruthy();
  expect(screen.queryByLabelText("Alterar variáveis")).toBeNull();
  expect(screen.queryByText("Convidar integrante")).toBeNull();
});
it("preserva um vínculo fora da alçada do líder", async () => {
  await open("Líder", ["secrets.write"]);
  expect(screen.queryByText("Editar permissões")).toBeNull();
});
it.each(["DEVELOPER", "VIEWER"])("não permite ao perfil %s editar vínculos", async (role) => {
  await open(role);
  expect(screen.queryByText("Editar permissões")).toBeNull();
  expect(screen.queryByText("Convidar integrante")).toBeNull();
});

it("explica que a liderança precisa ser retirada antes de remover o vínculo", async () => {
  await open("ADMIN", [], { leader: true });
  fireEvent.click(screen.getByText("Editar permissões"));
  const remove = screen.getByRole("button", { name: "Remover da equipe" });
  expect(remove).toBeDisabled();
  expect(remove).toHaveAccessibleDescription(/retire a liderança/);
  fireEvent.click(screen.getByRole("checkbox", { name: "Líder de equipe" }));
  expect(remove).toBeDisabled();
});

it("identifica integrantes inativos e oculta ações que a API rejeita", async () => {
  await open("ADMIN", [], { active: false });
  expect(screen.getByText("Conta inativa")).toBeInTheDocument();
  expect(screen.queryByText("Editar permissões")).toBeNull();
});

it("permite encontrar convites da equipe em uma página posterior", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn().mockImplementation((url: URL) =>
      Promise.resolve(
        Response.json(
          url.searchParams.has("cursor")
            ? {
                items: [
                  {
                    email: "convidado@example.test",
                    teamId: "equipe",
                    id: "convite",
                    createdAt: new Date(),
                    expiresAt: new Date(Date.now() + 60_000),
                  },
                ],
                nextCursor: null,
              }
            : { items: [], nextCursor: "proximo" },
        ),
      ),
    ),
  );
  renderPanel("ADMIN", <Invitations />);
  expect(await screen.findByText("convidado@example.test")).toBeInTheDocument();
  expect(screen.getByText("Pendente", { selector: "p" })).toBeInTheDocument();
  fireEvent.change(screen.getByRole("searchbox", { name: "Filtrar e-mail" }), {
    target: { value: "outro" },
  });
  expect(screen.queryByText("convidado@example.test")).not.toBeInTheDocument();
});

it("mantém a página no link de um registro de auditoria", async () => {
  navigation.searchStr = "?cursor=pagina%2Bdois";
  const fetch = vi.fn().mockResolvedValue(
    Response.json({
      items: [{ id: "registro", action: "LOGIN", result: "SUCCESS" }],
      nextCursor: "pagina+tres",
    }),
  );
  vi.stubGlobal("fetch", fetch);
  renderPanel("ADMIN", <Audit />);
  expect(await screen.findByRole("link", { name: "Abrir registro" })).toHaveAttribute(
    "href",
    "/auditoria?evento=registro&cursor=pagina%2Bdois#registro",
  );
  expect(screen.getByRole("link", { name: "Anteriores" })).toHaveAttribute(
    "href",
    "/auditoria?cursor=pagina%2Btres",
  );
  expect(fetch.mock.calls[0]![0].searchParams.get("cursor")).toBe("pagina+dois");
});
