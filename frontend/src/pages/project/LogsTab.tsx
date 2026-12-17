import { useCallback, useEffect, useState } from 'react'
import { api } from '../../api'
import { btnOutline, cardClass, inputClass } from '../../components/ui'
import { errorMessage } from '../../utils'
import { useProject } from './useProject'

export default function LogsTab() {
  const { app, status } = useProject()
  const [lines, setLines] = useState(100)
  const [logs, setLogs] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [copied, setCopied] = useState(false)

  const notPublished = status === 'NOT_PUBLISHED'

  const load = useCallback(async () => {
    if (notPublished) return
    setLoading(true)
    try {
      setLogs(await api.getLogs(app.id, lines))
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setLoading(false)
    }
  }, [app.id, lines, notPublished])

  useEffect(() => {
    const first = setTimeout(load, 0)
    return () => clearTimeout(first)
  }, [load])

  async function copy() {
    try {
      await navigator.clipboard.writeText(logs)
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      setError('Não foi possível copiar os logs.')
    }
  }

  return (
    <div className={`${cardClass} p-5`}>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2 text-xs text-slate-600">
          <label htmlFor="lines">Linhas</label>
          <select
            id="lines"
            className={`${inputClass} !w-24`}
            value={lines}
            onChange={(e) => setLines(Number(e.target.value))}
          >
            <option value={100}>100</option>
            <option value={200}>200</option>
            <option value={500}>500</option>
          </select>
        </div>
        <div className="flex gap-2">
          <button className={btnOutline} disabled={loading || notPublished} onClick={load}>
            Atualizar Logs
          </button>
          <button className={btnOutline} disabled={!logs} onClick={copy}>
            {copied ? 'Copiado!' : 'Copiar Logs'}
          </button>
        </div>
      </div>

      {error && <p className="mb-3 text-sm text-red-700">{error}</p>}

      {notPublished ? (
        <p className="text-sm text-slate-500">
          A aplicação ainda não foi publicada. Faça um deploy para ver os logs do container.
        </p>
      ) : (
        <pre className="h-80 overflow-auto rounded-xl border border-slate-200 bg-[#0d1117] p-4 font-mono text-xs leading-5 text-[#d7deea]">
          {logs || 'Sem logs para exibir.'}
        </pre>
      )}
    </div>
  )
}