import { AUTH_EXPIRED_EVENT, getToken } from '../auth/session'

export const BASE_URL: string = import.meta.env.VITE_API_URL ?? 'http://localhost:8080/api'

// Raiz do back-end (sem /api): o login com GitHub usa a rota OAuth2 do Spring Security.
export const GITHUB_LOGIN_URL = `${BASE_URL.replace(/\/api\/?$/, '')}/oauth2/authorization/github`

export class ApiError extends Error {
  status: number

  constructor(message: string, status: number) {
    super(message)
    this.status = status
  }
}

interface RequestOptions {
  method?: string
  body?: unknown
  auth?: boolean
  token?: string // token explícito (usado logo após o login com GitHub)
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', body, auth = true, token: tokenOverride } = options

  const headers: Record<string, string> = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const token = tokenOverride ?? getToken()
  if (auth && token) headers.Authorization = `Bearer ${token}`

  let res: Response
  try {
    res = await fetch(`${BASE_URL}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError('Não foi possível conectar à API. Verifique se o back-end está rodando.', 0)
  }

  if (!res.ok) {
    let message = `Erro ${res.status}`
    try {
      const data = await res.json()
      if (data?.message) message = data.message
    } catch {
      /* resposta sem corpo JSON */
    }
    // Fora das rotas de login/cadastro, 401/403 significa sessão inválida.
    if (auth && (res.status === 401 || res.status === 403)) {
      window.dispatchEvent(new Event(AUTH_EXPIRED_EVENT))
    }
    throw new ApiError(message, res.status)
  }

  if (res.status === 204) return undefined as T
  return (await res.json()) as T
}