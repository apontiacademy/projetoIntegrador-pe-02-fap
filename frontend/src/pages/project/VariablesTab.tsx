import { useCallback, useEffect, useState } from 'react'
import { api } from '../../api'
import { btnOutline, btnPrimary, cardClass, inputClass } from '../../components/ui'
import type { EnvKey } from '../../types'
import { errorMessage } from '../../utils'
import { useProject } from './useProject'

interface Editing {
  key: string
  value: string
  isNew: boolean
}

export default function VariablesTab() {
  const { app } = useProject()
  const [vars, setVars] = useState<EnvKey[]>([])
  const [editing, setEditing] = useState<Editing | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  const load = useCallback(async () => {
    try {
      setVars(await api.listEnv(app.id))
    } catch (e) {
      setError(errorMessage(e))
    }
  }, [app.id])

  useEffect(() => {
    const first = setTimeout(load, 0)
    return () => clearTimeout(first)
  }, [load])

  async function save() {
    if (!editing) return
    if (!editing.key.trim() || !editing.value) {
      setError('Informe a chave e o valor da variável.')
      return
    }
    setSaving(true)
    try {
      await api.saveEnv(app.id, editing.key.trim(), editing.value)
      setEditing(null)
      setError(null)
      await load()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  async function remove(v: EnvKey) {
    if (!window.confirm(`Excluir a variável ${v.key}?`)) return
    try {
      await api.deleteEnv(app.id, v.key)
      setError(null)
      await load()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className={`${cardClass} p-5`}>
      <div className="mb-4 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-800">
        Alterações nas variáveis de ambiente só entram em vigor após um novo deploy.
      </div>

      {error && <p className="mb-3 text-sm text-red-700">{error}</p>}

      <table className="w-full text-left text-sm">
        <thead className="text-xs text-slate-500">
          <tr>
            <th className="py-2 font-medium">Chave</th>
            <th className="py-2 font-medium">Valor</th>
            <th className="py-2 font-medium">Ações</th>
          </tr>
        </thead>
        <tbody>
          {vars.map((v) => (
            <tr key={v.id} className="border-t border-slate-100">
              <td className="py-3 font-mono text-xs">{v.key}</td>
              <td className="py-3 text-slate-500">••••••••</td>
              <td className="py-3">
                <div className="flex gap-2">
                  <button
                    className={btnOutline}
                    onClick={() => {
                      setError(null)
                      setEditing({ key: v.key, value: '', isNew: false })
                    }}
                  >
                    Editar
                  </button>
                  <button className={btnOutline} onClick={() => remove(v)}>
                    Excluir
                  </button>
                </div>
              </td>
            </tr>
          ))}
          {vars.length === 0 && (
            <tr>
              <td colSpan={3} className="py-6 text-center text-slate-500">
                Nenhuma variável cadastrada.
              </td>
            </tr>
          )}
        </tbody>
      </table>

      {editing ? (
        <div className="mt-4 flex flex-wrap gap-2 border-t border-slate-100 pt-4">
          <input
            className={`${inputClass} !w-56`}
            placeholder="CHAVE"
            value={editing.key}
            disabled={!editing.isNew}
            onChange={(e) => setEditing({ ...editing, key: e.target.value })}
          />
          <input
            className={`${inputClass} !w-64`}
            type="password"
            placeholder={editing.isNew ? 'Valor' : 'Novo valor'}
            value={editing.value}
            onChange={(e) => setEditing({ ...editing, value: e.target.value })}
          />
          <button className={btnPrimary} disabled={saving} onClick={save}>
            Salvar
          </button>
          <button
            className={btnOutline}
            onClick={() => {
              setEditing(null)
              setError(null)
            }}
          >
            Cancelar
          </button>
        </div>
      ) : (
        <button
          className={`${btnOutline} mt-4`}
          onClick={() => {
            setError(null)
            setEditing({ key: '', value: '', isNew: true })
          }}
        >
          + Adicionar Variável
        </button>
      )}
    </div>
  )
}