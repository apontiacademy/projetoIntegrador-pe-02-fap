import { useCallback, useEffect, useState } from 'react'
import { Link, NavLink, Outlet, useParams } from 'react-router-dom'
import { api } from '../../api'
import StatusBadge from '../../components/StatusBadge'
import { btnPrimary, cardClass } from '../../components/ui'
import type { Application, Deployment } from '../../types'
import { activeDeployment, appUrl, deriveStatus, errorMessage, isInProgress } from '../../utils'

export default function ProjectLayout() {
  const { id } = useParams()
  const [app, setApp] = useState<Application | null>(null)
  const [deployments, setDeployments] = useState<Deployment[]>([])
  const [error, setError] = useState<string | null>(null)
  const [starting, setStarting] = useState(false)

  const load = useCallback(async () => {
    if (!id) return
    try {
      const [application, history] = await Promise.all([
        api.getApplication(id),
        api.listDeployments(id),
      ])
      setApp(application)
      setDeployments(history)
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }, [id])

  useEffect(() => {
    const first = setTimeout(load, 0)
    return () => clearTimeout(first)
  }, [load])

  const status = deriveStatus(deployments)
  const inProgress = isInProgress(status)

  // Enquanto há deploy em andamento, atualiza a tela a cada 3 segundos.
  useEffect(() => {
    if (!inProgress) return
    const timer = setInterval(load, 3000)
    return () => clearInterval(timer)
  }, [inProgress, load])

  async function handleDeploy() {
    if (!id) return
    setStarting(true)
    try {
      await api.startDeploy(id)
      await load()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setStarting(false)
    }
  }

  if (!app) {
    return error ? (
      <div>
        <p className="mb-3 text-sm text-red-700">{error}</p>
        <Link to="/projetos" className="text-sm text-blue-700 hover:underline">
          ← Voltar para Projetos
        </Link>
      </div>
    ) : (
      <p className="text-sm text-slate-500">Carregando...</p>
    )
  }

  const base = `/projetos/${app.id}`
  const tabs = [
    { to: base, label: 'Visão Geral', end: true },
    { to: `${base}/variaveis`, label: 'Variáveis', end: false },
    { to: `${base}/historico`, label: 'Histórico', end: false },
    { to: `${base}/logs`, label: 'Logs', end: false },
    { to: `${base}/configuracoes`, label: 'Configurações', end: false },
  ]
  const isOnline = activeDeployment(deployments) !== undefined

  return (
    <div>
      <p className="mb-2 text-xs text-slate-500">
        <Link to="/projetos" className="hover:underline">Projetos</Link> / {app.name}
      </p>

      <div className={`${cardClass} mb-4 flex flex-wrap items-center justify-between gap-3 p-4`}>
        <div>
          <h1 className="text-lg font-semibold">{app.name}</h1>
          <p className="text-xs text-slate-500">
            {app.repoOwner}/{app.repoName} • {app.branch}
          </p>
        </div>
        <div className="flex items-center gap-3">
          <StatusBadge status={status} />
          {isOnline && (
            <a
              href={appUrl(app)}
              target="_blank"
              rel="noreferrer"
              className="text-sm text-blue-700 hover:underline"
            >
              {appUrl(app)}
            </a>
          )}
          <button className={btnPrimary} disabled={inProgress || starting} onClick={handleDeploy}>
            Fazer Deploy
          </button>
        </div>
      </div>

      {error && (
        <div className="mb-4 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </div>
      )}

      <nav className="mb-4 flex gap-5 border-b border-slate-200">
        {tabs.map((t) => (
          <NavLink
            key={t.to}
            to={t.to}
            end={t.end}
            className={({ isActive }) =>
              `-mb-px border-b-2 pb-2 text-sm ${
                isActive
                  ? 'border-blue-700 font-medium text-blue-700'
                  : 'border-transparent text-slate-600 hover:text-slate-900'
              }`
            }
          >
            {t.label}
          </NavLink>
        ))}
      </nav>

      <Outlet context={{ app, deployments, status, reload: load }} />
    </div>
  )
}