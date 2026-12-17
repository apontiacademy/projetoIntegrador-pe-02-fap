import type { Application, Deployment, ProjectStatus } from './types'

const IN_PROGRESS: ProjectStatus[] = ['QUEUED', 'BUILDING', 'PUBLISHING']

export function isInProgress(status: ProjectStatus): boolean {
  return IN_PROGRESS.includes(status)
}

// A API devolve os deploys do mais recente para o mais antigo.
export function deriveStatus(deployments: Deployment[]): ProjectStatus {
  return deployments.length === 0 ? 'NOT_PUBLISHED' : deployments[0].status
}

// Deploy que está rodando agora na VPS (no máximo um por aplicação).
export function activeDeployment(deployments: Deployment[]): Deployment | undefined {
  return deployments.find((d) => d.status === 'ONLINE')
}

export function appUrl(app: Application): string {
  return `http://localhost:${app.externalPort}`
}

export function deployLabel(d: Deployment): string {
  return d.deployNumber != null ? `deploy-${d.deployNumber}` : d.id.slice(0, 8)
}

// "ghcr.io/org/app:abc1234" -> "abc1234"
export function imageVersion(tag: string | null): string {
  if (!tag) return '—'
  return tag.split(':').pop() ?? tag
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  return new Date(iso).toLocaleString('pt-BR', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  })
}

export function errorMessage(e: unknown): string {
  return e instanceof Error ? e.message : 'Erro inesperado.'
}

export function slugify(text: string): string {
  return text
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 60)
}