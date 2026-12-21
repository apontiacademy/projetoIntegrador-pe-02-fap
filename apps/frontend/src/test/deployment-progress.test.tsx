import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  act,
  cleanup,
  fireEvent,
  render,
  renderHook,
  screen,
  waitFor,
} from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PanelContext, type Me } from "@/api/live";
import { Deployment } from "@/components/tp/deployment";
import { useDeploymentStatus } from "@/hooks/useDeploymentStatus";

vi.mock("@tanstack/react-router", () => ({
  useNavigate: () => vi.fn(),
  Link: ({ to, children }: { to: string; children: React.ReactNode }) => (
    <a href={to}>{children}</a>
  ),
}));

const statusUrl = "/api/v1/projects/project/operations/v2";
const timestamp = "2026-12-20T20:00:00Z";
const current = {
  id: "v1",
  type: "DEPLOY",
  operationNumber: 1,
  status: "SUCCEEDED",
  sha: "v1-sha",
  healthUrl: "http://127.0.0.1:4002/health",
  updatedAt: timestamp,
  active: true,
};
const queued = {
  id: "v2",
  type: "DEPLOY",
  operationNumber: 2,
  status: "QUEUED",
  updatedAt: timestamp,
};
const failed = { ...queued, status: "FAILED", errorCode: "BUILD_FAILED" };
const project = {
  name: "Teraploy Teste 3",
  teamId: "team",
  capabilities: ["deploy.run"],
  activeDeployment: current,
  configRevision: 1,
};

function response(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status });
}

function fixture() {
  const cache = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return function Providers({ children }: { children: React.ReactNode }) {
    return (
      <QueryClientProvider client={cache}>
        <PanelContext.Provider
          value={{
            me: { workerEnabled: true } as Me,
            team: { id: "team", name: "Equipe" },
            can: () => true,
          }}
        >
          {children}
        </PanelContext.Provider>
      </QueryClientProvider>
    );
  };
}

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe("acompanhamento do deploy", () => {
  it("oferece renovação quando o GitHub recusa o deploy antes da fila", async () => {
    const fetch = vi.fn(async (url: URL, options: RequestInit) => {
      if (url.pathname.endsWith("/auth/context")) return response({ csrfToken: "csrf" });
      if (url.pathname.endsWith("/github/account")) return response({ connected: true });
      if (url.pathname.endsWith("/deployments")) {
        if (options.method === "POST") return response({ code: "GITHUB_RECONNECT" }, 409);
        return response({ items: [], nextCursor: null });
      }
      return response(project);
    });
    vi.stubGlobal("fetch", fetch);
    render(<Deployment id="project" selectedTab="historico" onTabChange={vi.fn()} />, {
      wrapper: fixture(),
    });
    const deploy = await screen.findByRole("button", { name: "Fazer deploy" });
    await waitFor(() => expect(deploy).toBeEnabled());
    fireEvent.click(deploy);
    fireEvent.click(screen.getByRole("button", { name: "Confirmar operação" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Nenhuma operação foi enfileirada");
    expect(screen.getByRole("link", { name: "Renovar acesso aos repositórios" })).toHaveAttribute(
      "href",
      "/conta/vinculada",
    );
    expect(fetch.mock.calls.some(([url]) => url.pathname.includes("/operations/"))).toBe(false);
  });

  it("mantém a chave após perda da resposta e segue a operação retornada no retry", async () => {
    const keys: Array<string | null> = [];
    const fetch = vi.fn(async (url: URL, options: RequestInit) => {
      if (url.pathname.endsWith("/auth/context")) return response({ csrfToken: "csrf" });
      if (url.pathname.endsWith("/github/account")) return response({ connected: true });
      if (url.pathname === statusUrl) return response(failed);
      if (url.pathname.endsWith("/deployments")) {
        if (options.method !== "POST") return response({ items: [current], nextCursor: null });
        keys.push(new Headers(options.headers).get("Idempotency-Key"));
        if (keys.length === 1) throw new TypeError("resposta perdida");
        return response({ id: "v2", statusUrl }, 202);
      }
      return response(project);
    });
    vi.stubGlobal("fetch", fetch);
    render(<Deployment id="project" selectedTab="historico" onTabChange={vi.fn()} />, {
      wrapper: fixture(),
    });

    const deploy = await screen.findByRole("button", { name: "Fazer deploy" });
    await waitFor(() => expect(deploy).toBeEnabled());
    fireEvent.click(deploy);
    const confirm = screen.getByRole("button", { name: "Confirmar operação" });
    fireEvent.click(confirm);
    fireEvent.click(confirm);
    await screen.findByText(/O envio não foi confirmado/);
    expect(keys).toHaveLength(1);
    fireEvent.click(screen.getByRole("button", { name: "Confirmar operação" }));

    expect(await screen.findByText(/BUILD_FAILED/)).toBeVisible();
    expect(screen.getAllByText("Deploy #1")[0]).toBeVisible();
    expect(screen.getByText("Deploy #2")).toBeVisible();
    expect(screen.getAllByRole("link", { name: current.healthUrl })[0]).toBeVisible();
    expect(keys).toEqual([expect.any(String), keys[0]]);
  });

  it("segue a operação já existente ao receber 409", async () => {
    let submitted = false;
    let statusReads = 0;
    const fetch = vi.fn(async (url: URL, options: RequestInit) => {
      if (url.pathname.endsWith("/auth/context")) return response({ csrfToken: "csrf" });
      if (url.pathname.endsWith("/github/account")) return response({ connected: true });
      if (url.pathname === statusUrl) {
        statusReads += 1;
        if (statusReads === 1) return response({ code: "TEMPORARY_FAILURE" }, 503);
        return response({ ...queued, status: "RECONCILING" });
      }
      if (url.pathname.endsWith("/deployments")) {
        if (options.method !== "POST") return response({ items: [], nextCursor: null });
        submitted = true;
        return response({ code: "OPERATION_ACTIVE" }, 409);
      }
      return response({ ...project, latestOperation: submitted ? queued : undefined });
    });
    vi.stubGlobal("fetch", fetch);
    render(<Deployment id="project" selectedTab="historico" onTabChange={vi.fn()} />, {
      wrapper: fixture(),
    });

    const deploy = await screen.findByRole("button", { name: "Fazer deploy" });
    await waitFor(() => expect(deploy).toBeEnabled());
    fireEvent.click(deploy);
    fireEvent.click(screen.getByRole("button", { name: "Confirmar operação" }));
    expect(await screen.findByText(/Acompanhando a operação existente/)).toBeVisible();
    expect(await screen.findByText(/Não foi possível atualizar o estado do deploy/)).toBeVisible();
    expect(
      await screen.findByText(/Resultado ainda desconhecido/, {}, { timeout: 4500 }),
    ).toBeVisible();
    expect(screen.queryByText(/Não foi possível atualizar o estado do deploy/)).toBeNull();
    expect(screen.getByRole("button", { name: "Fazer deploy" })).toBeDisabled();
  }, 7000);

  it("para no estado terminal e aborta a consulta em andamento ao desmontar", async () => {
    const fetch = vi.fn().mockResolvedValueOnce(response(failed));
    vi.stubGlobal("fetch", fetch);
    const { result, unmount } = renderHook(
      () => useDeploymentStatus("projects/project", statusUrl),
      {
        wrapper: fixture(),
      },
    );
    await waitFor(() => expect(result.current.data?.status).toBe("FAILED"));
    await act(() => new Promise((resolve) => setTimeout(resolve, 3100)));
    expect(fetch).toHaveBeenCalledTimes(1);
    unmount();

    let signal: AbortSignal | undefined;
    fetch.mockImplementationOnce((_url, options: RequestInit) => {
      signal = options.signal ?? undefined;
      return new Promise(() => {});
    });
    const pending = renderHook(() => useDeploymentStatus("projects/project", statusUrl), {
      wrapper: fixture(),
    });
    await waitFor(() => expect(signal).toBeDefined());
    pending.unmount();
    expect(signal?.aborted).toBe(true);
  }, 7000);

  it("mostra o solicitante e consulta a origem mesmo fora da página do histórico", async () => {
    const source = { ...current, actorName: "Pessoa desenvolvedora" };
    const rollback = {
      ...current,
      id: "restore",
      type: "ROLLBACK",
      actorName: "Pessoa administradora",
      sourceId: source.id,
    };
    const originPath = `/api/v1/projects/project/deployments/${source.id}`;
    const fetch = vi.fn(async (url: URL) => {
      if (url.pathname === originPath) return response(source);
      if (url.pathname.endsWith("/github/account")) return response({ connected: true });
      if (url.pathname.endsWith("/deployments")) return response({ items: [], nextCursor: null });
      return response({ ...project, activeDeployment: rollback });
    });
    vi.stubGlobal("fetch", fetch);
    render(<Deployment id="project" selectedTab="historico" onTabChange={vi.fn()} />, {
      wrapper: fixture(),
    });
    expect(await screen.findByText("Solicitado por Pessoa administradora")).toBeVisible();
    const panel = screen.getByText("Origem da restauração").closest("details")!;
    expect(fetch.mock.calls.some(([url]) => url.pathname === originPath)).toBe(false);
    panel.open = true;
    fireEvent(panel, new Event("toggle"));
    expect(await screen.findByText("Origem da restauração · Deploy #1")).toBeVisible();
    expect(screen.getByText("Solicitado por Pessoa desenvolvedora")).toBeVisible();
  });

  it("confirma a versão histórica com a revisão atual das variáveis e envia If-Match", async () => {
    const target = {
      ...current,
      id: "previous",
      active: false,
      internalPort: 8181,
      healthPath: "/ready",
      digest: "sha256:historico",
    };
    const submitted = vi.fn();
    const fetch = vi.fn(async (url: URL, options: RequestInit) => {
      if (url.pathname.endsWith("/auth/context")) return response({ csrfToken: "csrf" });
      if (url.pathname.endsWith("/github/account")) return response({ connected: true });
      if (url.pathname.endsWith("/deployments"))
        return response({ items: [target], nextCursor: null });
      if (url.pathname.endsWith("/rollback")) {
        submitted(url.pathname, new Headers(options.headers).get("If-Match"));
        return response({ id: "v2", statusUrl }, 202);
      }
      if (url.pathname === statusUrl) return response(queued);
      return response({
        ...project,
        capabilities: ["deploy.rollback"],
        configRevision: 9,
        internalPort: 8080,
        healthPath: "/health",
      });
    });
    vi.stubGlobal("fetch", fetch);
    render(<Deployment id="project" selectedTab="historico" onTabChange={vi.fn()} />, {
      wrapper: fixture(),
    });
    const restore = await screen.findByRole("button", { name: "Restaurar versão" });
    await waitFor(() => expect(restore).toBeEnabled());
    fireEvent.click(restore);
    expect(screen.getByText("8181")).toBeVisible();
    expect(screen.getByText("/ready")).toBeVisible();
    expect(screen.getByText("9")).toBeVisible();
    expect(screen.getAllByText("sha256:historico").length).toBeGreaterThan(1);
    fireEvent.click(screen.getByRole("button", { name: "Confirmar operação" }));
    await waitFor(() =>
      expect(submitted).toHaveBeenCalledWith(
        "/api/v1/projects/project/deployments/previous/rollback",
        '"9"',
      ),
    );
  });

  it("muda o limite, atualiza e copia apenas o texto visível, sem interpretar HTML", async () => {
    const copy = vi.fn().mockResolvedValue(undefined);
    const clipboard = Object.getOwnPropertyDescriptor(navigator, "clipboard");
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText: copy },
    });
    const calls: string[] = [];
    const fetch = vi.fn(async (url: URL) => {
      if (url.pathname.endsWith("/github/account")) return response({ connected: true });
      if (url.pathname.endsWith("/logs")) {
        const tail = url.searchParams.get("tail")!;
        calls.push(tail);
        return response({ runtime: "ACTIVE", text: `<b>${tail}</b>`, truncated: tail === "500" });
      }
      return response({ ...project, capabilities: ["logs.read"] });
    });
    vi.stubGlobal("fetch", fetch);
    try {
      const view = render(<Deployment id="project" selectedTab="logs" onTabChange={vi.fn()} />, {
        wrapper: fixture(),
      });
      await screen.findByText("<b>100</b>");
      const limit = screen.getByRole("combobox", { name: "Linhas" });
      fireEvent.change(limit, { target: { value: "200" } });
      await screen.findByText("<b>200</b>");
      fireEvent.change(limit, { target: { value: "500" } });
      await screen.findByText("<b>500</b>");
      expect(screen.getByText(/A saída foi limitada/)).toBeVisible();
      expect(view.container.querySelector("pre b")).toBeNull();
      fireEvent.click(screen.getByRole("button", { name: "Copiar logs" }));
      await screen.findByText("Logs copiados.");
      expect(copy).toHaveBeenCalledWith("<b>500</b>");
      fireEvent.click(screen.getByRole("button", { name: "Atualizar logs" }));
      await waitFor(() => expect(calls).toEqual(["100", "200", "500", "500"]));
    } finally {
      if (clipboard) Object.defineProperty(navigator, "clipboard", clipboard);
      else Reflect.deleteProperty(navigator, "clipboard");
    }
  });

  it.each([
    [null, 200, "INACTIVE", "Nenhuma versão publicada neste projeto."],
    [current, 200, "INACTIVE", "O contêiner da versão publicada está parado."],
    [current, 200, "ACTIVE", "Nenhuma linha disponível."],
    [current, 503, "INACTIVE", "Consulta indisponível."],
    [current, 403, "INACTIVE", "Você não tem permissão para consultar os logs deste projeto."],
  ])(
    "exibe o estado de logs do painel (%s, %s, %s)",
    async (activeDeployment, code, runtime, label) => {
      vi.stubGlobal(
        "fetch",
        vi.fn(async (url: URL) => {
          if (url.pathname.endsWith("/github/account")) return response({ connected: true });
          if (url.pathname.endsWith("/logs"))
            return response(
              { runtime, text: "", truncated: false, message: "Consulta indisponível." },
              code,
            );
          return response({ ...project, activeDeployment, capabilities: ["logs.read"] });
        }),
      );
      render(<Deployment id="project" selectedTab="logs" onTabChange={vi.fn()} />, {
        wrapper: fixture(),
      });
      expect(await screen.findByText(label)).toBeVisible();
      expect(screen.getByRole("button", { name: "Copiar logs" })).toBeDisabled();
    },
  );

  it("mantém o histórico para Viewer sem consultar logs ou mostrar controles privilegiados", async () => {
    const fetch = vi.fn(async (url: URL) => {
      if (url.pathname.endsWith("/github/account")) return response({ connected: true });
      if (url.pathname.endsWith("/deployments"))
        return response({ items: [current], nextCursor: null });
      return response({ ...project, capabilities: [] });
    });
    vi.stubGlobal("fetch", fetch);
    render(<Deployment id="project" selectedTab="logs" onTabChange={vi.fn()} />, {
      wrapper: fixture(),
    });
    expect(
      await screen.findByText("Você não tem permissão para consultar os logs deste projeto."),
    ).toBeVisible();
    expect(await screen.findByRole("heading", { name: "Histórico de deploys" })).toBeVisible();
    expect(screen.queryByRole("button", { name: /logs|restaurar versão/i })).toBeNull();
    expect(fetch.mock.calls.some(([url]) => url.pathname.endsWith("/logs"))).toBe(false);
  });
});
