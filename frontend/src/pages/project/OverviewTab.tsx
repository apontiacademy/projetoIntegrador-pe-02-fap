import { cardClass } from '../../components/ui'
import type { ProjectStatus } from '../../types'
import {
  activeDeployment,
  appUrl,
  deployLabel,
  formatDateTime,
  isInProgress,
} from '../../utils'
import { useProject } from './useProject'

const STEPS = [
  'Pipeline disparada',
  'Build e testes no GitHub',
  'Imagem publicada no GHCR',
  'Publicação via SSH na VPS local',
  'Aplicação Online',
]

// Quantas etapas já foram concluídas em cada status do deploy.
const DONE_STEPS: Partial<Record<ProjectStatus, number>> = {
  QUEUED: 0,
  BUILDING: 1,
  PUBLISHING: 3,
  ONLINE: 5,
}

const STEP_STYLES = {
  done: 'border-green-300 bg-green-50 text-green-800',
  current: 'border-blue-500 bg-white text-blue-700',
  pending: 'border-slate-200 bg-white text-slate-400',
}

export default function OverviewTab() {
  const { app, deployments, status } = useProject()
  const latest = deployments[0]
  const inProgress = isInProgress(status)
  const done = DONE_STEPS[status]
  const previousOnline = activeDeployment(deployments)

  function stepState(index: number): keyof typeof STEP_STYLES {
    if (done === undefined) return 'pending'
    if (index < done) return 'done'
    if (index === done && inProgress) return 'current'
    return 'pending'
  }

  return (
    <div className="space-y-4">
      <div className={`${cardClass} p-5`}>
        <h2 className="text-sm font-semibold">
          Deploy atual{' '}
          <span className="font-normal text-slate-500">
            {latest ? `${deployLabel(latest)} • iniciado ${formatDateTime(latest.startedAt)}` : '—'}
          </span>
        </h2>

        <div className="mt-4 grid gap-2 sm:grid-cols-5">
          {STEPS.map((label, index) => (
            <div
              key={label}
              className={`rounded-md border p-3 text-center text-xs ${STEP_STYLES[stepState(index)]}`}
            >
              <div className="mb-1 font-semibold">{index + 1}</div>
              {label}
            </div>
          ))}
        </div>

        <div className="mt-4 text-xs text-slate-500">
          {inProgress && (
            <p>
              Deploy em andamento: o botão Fazer Deploy fica desabilitado e a tela atualiza sozinha
              a cada poucos segundos.
            </p>
          )}
          {status === 'ONLINE' && <p>A aplicação está online em {appUrl(app)}.</p>}
          {status === 'NOT_PUBLISHED' && (
            <p>Este projeto ainda não foi publicado. Clique em Fazer Deploy.</p>
          )}
          {status === 'ERROR' && (
            <div className="rounded-md border border-red-200 bg-red-50 p-3 text-red-700">
              <p className="font-medium">O último deploy falhou.</p>
              {latest?.errorMessage && <p className="mt-1">{latest.errorMessage}</p>}
              {previousOnline && (
                <p className="mt-1">
                  A versão anterior ({deployLabel(previousOnline)}) continua online.
                </p>
              )}
            </div>
          )}
        </div>
      </div>

      <div className={`${cardClass} p-5`}>
        <h2 className="mb-3 text-sm font-semibold">Informações do projeto</h2>
        <dl className="grid gap-x-6 gap-y-3 text-sm sm:grid-cols-2">
          <Info label="Slug" value={app.slug} />
          <Info label="Repositório" value={`${app.repoOwner}/${app.repoName}`} />
          <Info label="Branch" value={app.branch} />
          <Info label="Workflow" value={app.workflowFile} />
          <Info label="Porta interna" value={String(app.internalPort)} />
          <Info label="Porta externa" value={String(app.externalPort)} />
        </dl>
      </div>
    </div>
  )
}

function Info({ label, value }: { label: string; value: string }) {
  return (
    <div>
      <dt className="text-xs text-slate-500">{label}</dt>
      <dd className="font-medium">{value}</dd>
    </div>
  )
}