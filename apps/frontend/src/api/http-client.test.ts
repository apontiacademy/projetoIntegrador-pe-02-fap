import { afterEach, describe, expect, it, vi } from "vitest";
import { createHttpClient } from "./http-client";

afterEach(() => vi.unstubAllGlobals());
describe("cliente da API privada", () => {
  it.each([401, 403, 404, 409, 412])("preserva o erro HTTP %i e sua correlação", async (status) => {
    const expire = vi.fn();
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(Response.json({ code: "ERROR", requestId: "req-7" }, { status })),
    );
    await expect(createHttpClient(expire).request("teams", (x) => x)).rejects.toMatchObject({
      status,
      requestId: "req-7",
    });
    expect(expire).toHaveBeenCalledTimes(status === 401 ? 1 : 0);
  });
  it("protege mutações e aceita respostas sem corpo", async () => {
    const send = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", send);
    const client = createHttpClient(vi.fn());
    await expect(
      client.request("projects/p", (x) => x, { method: "DELETE" }),
    ).rejects.toMatchObject({ code: "CSRF_REQUIRED" });
    expect(send).not.toHaveBeenCalled();
    client.setCsrfToken("token-de-teste");
    await expect(
      client.request("projects/p", (x) => x, {
        method: "DELETE",
        ifMatch: "rev-1",
        idempotencyKey: "op-1",
      }),
    ).resolves.toBeUndefined();
    const [url, options] = send.mock.calls[0]!;
    expect(url.pathname).toBe("/api/v1/projects/p");
    expect(options.headers.get("X-CSRF-Token")).toBe("token-de-teste");
    expect(options.headers.get("If-Match")).toBe("rev-1");
    expect(options.headers.get("Idempotency-Key")).toBe("op-1");
    expect(options.credentials).toBe("same-origin");
  });
  it("valida respostas e limita o destino à API", async () => {
    const client = createHttpClient(vi.fn());
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json({ status: "ok" })));
    expect(
      await client.request("health/live", (value) => {
        if (!value || typeof value !== "object" || !("status" in value))
          throw Error("Contrato inválido");
        return value.status;
      }),
    ).toBe("ok");
    await expect(client.request("https://example.org/", (x) => x)).rejects.toThrow("mesma origem");
  });
});
