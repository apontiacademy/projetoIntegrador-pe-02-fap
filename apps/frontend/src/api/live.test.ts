import { afterEach, expect, it, vi } from "vitest";
import { act, renderHook } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createElement, type ReactNode } from "react";
import { phaseName, write, oauth, useTask, type Op } from "./live";
afterEach(() => vi.unstubAllGlobals());

it("ignora um segundo envio antes da atualização do estado do botão", async () => {
  const client = new QueryClient();
  const { result, unmount } = renderHook(useTask, {
    wrapper: ({ children }: { children: ReactNode }) =>
      createElement(QueryClientProvider, { client }, children),
  });
  const first = vi.fn(async () => {});
  const second = vi.fn(async () => {});
  await act(async () => {
    await Promise.all([result.current.run(first), result.current.run(second)]);
  });
  expect(first).toHaveBeenCalledOnce();
  expect(second).not.toHaveBeenCalled();
  await act(async () => result.current.run(second));
  expect(second).toHaveBeenCalledOnce();
  unmount();
});

it("usa CSRF da sessão antes de solicitar o deploy e preserva sua chave", async () => {
  const fetch = vi
    .fn()
    .mockResolvedValueOnce(Response.json({ csrfToken: "contexto" }))
    .mockResolvedValueOnce(Response.json({ id: "op" }, { status: 202 }));
  vi.stubGlobal("fetch", fetch);
  await expect(
    write("projects/1/deployments", {}, "POST", { idempotencyKey: "chave" }),
  ).resolves.toEqual({ id: "op" });
  expect(fetch.mock.calls[0]![0].pathname).toBe("/api/v1/auth/context");
  const [url, init] = fetch.mock.calls[1]!;
  expect(url.pathname).toBe("/api/v1/projects/1/deployments");
  expect(init.headers.get("Idempotency-Key")).toBe("chave");
  expect(init.headers.get("X-CSRF-Token")).toBe("contexto");
  expect(init.credentials).toBe("same-origin");
});

it("não envia o formulário se a obtenção do CSRF falhar", async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json({ code: "DENIED" }, { status: 403 }));
  vi.stubGlobal("fetch", fetch);
  await expect(write("teams", { name: "Equipe" })).rejects.toMatchObject({ status: 403 });
  expect(fetch).toHaveBeenCalledTimes(1);
});

it.each([
  ["github", "https://github.com.example.org/"],
  ["gitlab", "https://gitlab.com.example.org/"],
  ["gitlab", "https://github.com/"],
] as const)(
  "impede redirecionamentos OAuth de %s para uma origem diferente",
  async (provider, url) => {
    const fetch = vi
      .fn()
      .mockResolvedValueOnce(Response.json({ csrfToken: "contexto" }))
      .mockResolvedValueOnce(Response.json({ url }));
    vi.stubGlobal("fetch", fetch);
    await expect(oauth(provider, { purpose: "login" })).rejects.toThrow();
    expect(fetch.mock.calls[1]![0].pathname).toBe("/api/v1/" + provider + "/start");
    expect(JSON.parse(fetch.mock.calls[1]![1].body)).toEqual({ purpose: "login" });
  },
);

it.each([
  ["QUEUED", "Na fila"],
  ["RUNNING", "Em execução"],
  ["FAILED", "Falhou"],
  ["SUCCEEDED", "Publicada"],
  ["RECONCILING", "Verificando resultado"],
])("traduz o estado %s da operação", (status, name) => {
  expect(phaseName({ status } as Op)).toBe(name);
});
