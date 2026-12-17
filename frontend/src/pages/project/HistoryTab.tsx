import { useState } from 'react'
import { api } from '../../api'
import StatusBadge from '../../components/StatusBadge'
import { btnOutline, btnPrimary, cardClass } from '../../components/ui'
import type { Deployment } from '../../types'
import {
  deployLabel,
  errorMessage,
  formatDateTime,
  imageVersion,
  isInProgress,
} from '../../utils'
import { useProject } from './useProject'

export default function HistoryTab() {
  const { app, deployments, status, reload } = useProject()
  const [target, setTarget] = useState<Deployment | null>(null)
  const [restoring, setRestoring] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const busy = isInProgress(status) || restoring

  async function restore() {
    if (!target) return
    setRestoring(true)
    try {
      await api.rollback(app.id, target.id)
      setTarget(null)
      setError(null)
      await reload()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setRestoring(false)
    }
  }

  return (
    <div className={`${cardClass} p-5`}>
      {error && <p className="mb-3 text-sm text-red-700">{error}</p>}

      <table className="w-full text-left text-sm">
        <thead className="text-xs text-slate-500">
          <tr>
            <th className="py-2 font-medium">Versão</th>
            <th className="py-2 font-medium">Início</th>
            <th className="py-2 font-medium">Status</th>
            <th className="py-2 font-medium">Branch / ref</th>
            <th className="py-2 font-medium">Imagem</th>
            <th className="py-2 font-medium">Ação</th>
          </tr>
        </thead>
        <tbody>
          {deployments.map((d) => {
            const canRestore = d.status === 'COMPLETED' && !!d.imageTag
            return (
              <tr key={d.id} className="border-t border-slate-100 align-top">
                <td className="py-3 font-medium">
                  {deployLabel(d)}
                  {d.status === 'ONLINE' && (
                    <span className="ml-1 text-xs font-normal text-green-700">ativa</span>
                  )}
                  {d.rollback && (
                    <span className="ml-1 text-xs font-normal text-slate-500">(rollback)</span>
                  )}
                </td>
                <td className="py-3">{formatDateTime(d.startedAt)}</td>
                <td className="py-3">
                  <StatusBadge status={d.status} />
                  {d.status === 'ERROR' && d.errorMessage && (
                    <p className="mt-1 max-w-xs text-xs text-red-700">{d.errorMessage}</p>
                  )}
                </td>
                <td className="py-3 text-slate-600">{d.gitRef}</td>
                <td className="py-3 font-mono text-xs text-slate-600">{imageVersion(d.imageTag)}</td>
                <td className="py-3">
                  {canRestore ? (
                    <button className={btnOutline} disabled={busy} onClick={() => setTarget(d)}>
                      Restaurar Versão
                    </button>
                  ) : (
                    <span className="text-xs text-slate-400">
                      {d.status === 'ONLINE' ? 'Versão atual' : 'Sem restauração'}
                    </span>
                  )}
                </td>
              </tr>
            )
          })}
          {deployments.length === 0 && (
            <tr>
              <td colSpan={6} className="py-6 text-center text-slate-500">
                Nenhum deploy realizado ainda.
              </td>
            </tr>
          )}
        </tbody>
      </table>

      {target && (
        <div className="mt-4 rounded-md border border-slate-200 p-4">
          <p className="mb-3 text-sm">
            Deseja restaurar o container para a imagem {deployLabel(target)}?
          </p>
          <div className="flex gap-2">
            <button className={btnOutline} disabled={restoring} onClick={() => setTarget(null)}>
              Cancelar
            </button>
            <button className={btnPrimary} disabled={restoring} onClick={restore}>
              {restoring ? 'Restaurando...' : 'Restaurar'}
            </button>
          </div>
        </div>
      )}
    </div>
  )
}