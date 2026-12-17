import type {
  Application,
  AuthResult,
  CreateApplicationInput,
  Deployment,
  EnvKey,
  GitHubRepository,
  User,
} from '../types'
import { request } from './http'

export const api = {
  // Autenticação
  login: (email: string, password: string) =>
    request<AuthResult>('/auth/login', { method: 'POST', body: { email, password }, auth: false }),

  register: (name: string, email: string, password: string) =>
    request<AuthResult>('/auth/register', {
      method: 'POST',
      body: { name, email, password },
      auth: false,
    }),

  // Usuário logado (usado após o login com GitHub, quando só temos o token)
  me: (token: string) => request<User>('/auth/me', { token }),

  // Repositórios do GitHub em que o usuário pode fazer deploy
  listRepositories: () => request<GitHubRepository[]>('/github/repositories'),

  // Projetos
  listApplications: () => request<Application[]>('/applications'),

  getApplication: (id: string) => request<Application>(`/applications/${id}`),

  createApplication: (input: CreateApplicationInput) =>
    request<Application>('/applications', { method: 'POST', body: input }),

  updateApplication: (
    id: string,
    input: { name: string; branch: string; workflowFile: string; internalPort: number },
  ) => request<Application>(`/applications/${id}`, { method: 'PUT', body: input }),

  deleteApplication: (id: string) =>
    request<void>(`/applications/${id}`, { method: 'DELETE' }),

  // Variáveis de ambiente (a API nunca devolve os valores)
  listEnv: (id: string) => request<EnvKey[]>(`/applications/${id}/env`),

  saveEnv: (id: string, key: string, value: string) =>
    request<EnvKey>(`/applications/${id}/env`, { method: 'PUT', body: { key, value } }),

  deleteEnv: (id: string, key: string) =>
    request<void>(`/applications/${id}/env/${encodeURIComponent(key)}`, { method: 'DELETE' }),

  // Deploys
  listDeployments: (id: string) => request<Deployment[]>(`/applications/${id}/deployments`),

  startDeploy: (id: string) =>
    request<Deployment>(`/applications/${id}/deployments`, { method: 'POST' }),

  rollback: (id: string, deploymentId: string) =>
    request<Deployment>(`/applications/${id}/deployments/${deploymentId}/rollback`, {
      method: 'POST',
    }),

  // Logs do container
  getLogs: async (id: string, lines: number) => {
    const res = await request<{ logs: string }>(`/applications/${id}/logs?lines=${lines}`)
    return res.logs
  },
}