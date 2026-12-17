import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api'
import StatusBadge from '../components/StatusBadge'
import { btnDisabledLook, btnOutline, btnPrimary, cardClass, inputClass } from '../components/ui'
import type { Application, Deployment } from '../types'
import {
  activeDeployment,
  appUrl,
  deployLabel,
  deriveStatus,
  errorMessage,
  formatDateTime,
  isInProgress,
} from '../utils'

interface Row {
  app: Application
  deployments: Deployment[]
}

type StatusFilter = 'all' | 'online' | 'running' | 'error'

export default function ProjectsPage() {
  const [rows, setRows] = useState<Row[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [search, setSearch] = useState('')
  const [filter, setFilter] = useState<StatusFilter>('all')

  const load = useCallback(async () => {
    try {
      const apps = await api.listApplications()
      // A API não informa o status do projeto: ele vem do histórico de deploys.
      const loaded = await Promise.all(
        apps.map(async (app) => ({
          app,
          deployments: await api.listDeployments(app.id).catch(() => [] as Deployment[]),
        })),
      )
      loaded.sort((a, b) => b.app.createdAt.localeCompare(a.app.createdAt))
      setRows(loaded)
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    const first = setTimeout(load, 0)
    return () => clearTimeout(first)
  }, [load])

  const anyInProgress = rows.some((r) => isInProgress(deriveStatus(r.deployments)))
  useEffect(() => {
    if (!anyInProgress) return
    const timer = setInterval(load, 3000)
    return () => clearInterval(timer)
  }, [anyInProgress, load])

  async function handleDeploy(id: string) {
    try {
      await api.startDeploy(id)
      setError(null)
      await load()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  const visible = rows.filter(({ app, deployments }) => {
    if (!app.name.toLowerCase().includes(search.trim().toLowerCase())) return false
    const status = deriveStatus(deployments)
    if (filter === 'online') return status === 'ONLINE'
    if (filter === 'running') return isInProgress(status)
    if (filter === 'error') return status === 'ERROR'
    return true
  })

  return (
    <div>
      <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-semibold">Projetos</h1>
        <div className="flex flex-wrap items-center gap-2">
          <input
            className={`${inputClass} !w-52`}
            placeholder="Buscar por nome"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
          <select
            className={`${inputClass} !w-40`}
            value={filter}
            onChange={(e) => setFilter(e.target.value as StatusFilter)}
          >
            <option value="all">Todos</option>
            <option value="online">Online</option>
            <option value="running">Em andamento</option>
            <option value="error">Erro</option>
          </select>
          <Link to="/projetos/novo" className={btnPrimary}>
            + Novo Projeto
          </Link>
        </div>
      </div>

      {error && (
        <div className="mb-4 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </div>
      )}

      {loading ? (
        <p className="text-sm text-slate-500">Carregando...</p>
      ) : rows.length === 0 ? (
        <div className={`${cardClass} p-10 text-center`}>
          <p className="mb-4 text-sm text-slate-600">
            Você ainda não tem nenhum projeto cadastrado.
          </p>
          <Link to="/projetos/novo" className={btnPrimary}>
            Cadastrar Primeiro Projeto
          </Link>
        </div>
      ) : (
        <div className={`${cardClass} overflow-x-auto`}>
          <table className="w-full min-w-[800px] text-left text-sm">
            <thead className="text-xs text-slate-500">
              <tr>
                <th className="px-4 py-3 font-medium">Projeto</th>
                <th className="px-4 py-3 font-medium">Status Atual</th>
                <th className="px-4 py-3 font-medium">Endereço de Acesso</th>
                <th className="px-4 py-3 font-medium">Último Deploy</th>
                <th className="px-4 py-3 font-medium">Ações Rápidas</th>
              </tr>
            </thead>
            <tbody>
              {visible.map(({ app, deployments }) => {
                const status = deriveStatus(deployments)
                const last = deployments[0]
                const isOnline = activeDeployment(deployments) !== undefined
                return (
                  <tr key={app.id} className="border-t border-slate-100">
                    <td className="px-4 py-3">
                      <Link to={`/projetos/${app.id}`} className="font-medium hover:underline">
                        {app.name}
                      </Link>
                      <div className="text-xs text-slate-500">
                        {app.repoOwner}/{app.repoName} • {app.branch}
                      </div>
                    </td>
                    <td className="px-4 py-3">
                      <StatusBadge status={status} />
                    </td>
                    <td className="px-4 py-3">
                      {isOnline ? (
                        <a
                          href={appUrl(app)}
                          target="_blank"
                          rel="noreferrer"
                          className="text-blue-700 hover:underline"
                        >
                          {appUrl(app)}
                        </a>
                      ) : (
                        <span className="text-slate-400">{appUrl(app)}</span>
                      )}
                    </td>
                    <td className="px-4 py-3">
                      <div>{last ? deployLabel(last) : '—'}</div>
                      <div className="text-xs text-slate-500">
                        {last ? formatDateTime(last.startedAt) : '—'}
                      </div>
                    </td>
                    <td className="px-4 py-3">
                      <div className="flex gap-2">
                        <button
                          className={btnOutline}
                          disabled={isInProgress(status)}
                          onClick={() => handleDeploy(app.id)}
                        >
                          Fazer Deploy
                        </button>
                        <Link to={`/projetos/${app.id}`} className={btnOutline}>
                          Gerenciar
                        </Link>
                        {isOnline ? (
                          <a href={appUrl(app)} target="_blank" rel="noreferrer" className={btnOutline}>
                            Abrir App
                          </a>
                        ) : (
                          <span className={`${btnOutline} ${btnDisabledLook}`}>Abrir App</span>
                        )}
                      </div>
                    </td>
                  </tr>
                )
              })}
              {visible.length === 0 && (
                <tr>
                  <td colSpan={5} className="px-4 py-6 text-center text-slate-500">
                    Nenhum projeto encontrado com esse filtro.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}