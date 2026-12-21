export class ApiError extends Error {
  constructor(readonlyStatus: number, code: string, message: string, requestId?: string) {
    super(message);
    this.name = "ApiError";
    this.status = readonlyStatus;
    this.code = code;
    this.requestId = requestId;
  }
  readonly status: number;
  readonly code: string;
  readonly requestId: string | undefined;
}

interface RequestOptions {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  body?: unknown;
  signal?: AbortSignal;
  idempotencyKey?: string;
  ifMatch?: string;
}

export function createHttpClient(onSessionExpired: () => void) {
  let csrfToken: string | undefined;

  async function request<T>(
    path: string,
    decode: (data: unknown) => T,
    options: RequestOptions = {},
  ): Promise<T> {
    const base = new URL("/api/v1/", window.location.origin);
    const url = new URL(path, base);
    if (url.origin !== base.origin || !url.pathname.startsWith(base.pathname)) {
      throw new Error("O recurso precisa pertencer à API de mesma origem.");
    }
    const method = options.method ?? "GET";
    const headers = new Headers({ Accept: "application/json" });
    if (method !== "GET") {
      if (!csrfToken) throw new ApiError(0, "CSRF_REQUIRED", "A sessão precisa de um token CSRF.");
      headers.set("X-CSRF-Token", csrfToken);
    }
    if (options.body !== undefined) headers.set("Content-Type", "application/json");
    if (options.idempotencyKey) headers.set("Idempotency-Key", options.idempotencyKey);
    if (options.ifMatch) headers.set("If-Match", options.ifMatch);
    const response = await fetch(url, {
      method,
      headers,
      body: JSON.stringify(options.body),
      credentials: "same-origin",
      cache: "no-store",
      redirect: "error",
      signal: options.signal ?? null,
    });
    const text = await response.text();
    let data: unknown;
    if (text) {
      try {
        data = JSON.parse(text);
      } catch {
        if (response.ok)
          throw new ApiError(
            response.status,
            "INVALID_RESPONSE",
            "A API retornou uma resposta inválida.",
          );
      }
    }
    if (!response.ok) {
      if (response.status === 401) {
        csrfToken = undefined;
        onSessionExpired();
      }
      const fault = data && typeof data === "object" ? data : {};
      const code = "code" in fault && typeof fault.code === "string" ? fault.code : "HTTP_ERROR";
      const message =
        "message" in fault && typeof fault.message === "string"
          ? fault.message
          : "Não foi possível concluir a operação.";
      const requestId =
        "requestId" in fault && typeof fault.requestId === "string"
          ? fault.requestId
          : (response.headers.get("X-Request-Id") ?? undefined);
      throw new ApiError(response.status, code, message, requestId);
    }
    return decode(data);
  }
  return {
    request,
    setCsrfToken(token?: string) {
      csrfToken = token;
    },
  };
}
