import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../api'
import { btnDanger, btnPrimary, cardClass, inputClass, labelClass } from '../../components/ui'
import { errorMessage } from '../../utils'
import { useProject } from './useProject'

export default function SettingsTab() {
  const { app, status, reload } = useProject()
  const navigate = useNavigate()
  const [name, setName] = useState(app.name)
  const [branch, setBranch] = useState(app.branch)
  const [workflowFile, setWorkflowFile] = useState(app.workflowFile)
  const [internalPort, setInternalPort] = useState(String(app.internalPort))
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<string | null>(null)

  async function save() {
    const port = Number(internalPort)
    if (!name.trim() || !branch.trim() || !workflowFile.trim() || !Number.isInteger(port) || port < 1 || port > 65535) {
      setMessage('Preencha todos os campos com valores válidos.')
      return
    }
    setBusy(true)
    try {
      await api.updateApplication(app.id, { name, branch, workflowFile, internalPort: port })
      await reload()
      setMessage('Salvo. As mudanças valem a partir do próximo deploy.')
    } catch (e) {
      setMessage(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  async function remove() {
    if (!window.confirm(`Excluir o projeto ${app.name}? O contêiner, as variáveis e o histórico serão apagados.`)) return
    setBusy(true)
    try {
      await api.deleteApplication(app.id)
      navigate('/projetos')
    } catch (e) {
      setMessage(errorMessage(e))
      setBusy(false)
    }
  }

  const fields = [
    { label: 'Nome do Projeto', value: name, set: setName },
    { label: 'Branch de Deploy', value: branch, set: setBranch },
    { label: 'Arquivo de Workflow', value: workflowFile, set: setWorkflowFile },
    { label: 'Porta interna', value: internalPort, set: setInternalPort },
  ]

  return (
    <div className="space-y-4">
      <div className={`${cardClass} p-5`}>
        <h2 className="mb-4 text-sm font-semibold">Configurações do projeto</h2>
        <div className="grid gap-4 md:grid-cols-2">
          {fields.map((f) => (
            <div key={f.label}>
              <label className={labelClass}>{f.label}</label>
              <input className={inputClass} value={f.value} onChange={(e) => f.set(e.target.value)} />
            </div>
          ))}
        </div>
        {message && <p className="mt-3 text-sm text-slate-600">{message}</p>}
        <button className={`${btnPrimary} mt-4`} disabled={busy} onClick={save}>
          Salvar alterações
        </button>
      </div>

      <div className="rounded-2xl border border-red-200 bg-red-50 p-5">
        <h2 className="text-sm font-semibold text-red-800">Excluir projeto</h2>
        <p className="mb-3 mt-1 text-xs text-red-700">
          Remove o contêiner e os dados do projeto. O repositório no GitHub não é alterado.
        </p>
        <button
          className={btnDanger}
          disabled={busy || status === 'QUEUED' || status === 'BUILDING' || status === 'PUBLISHING'}
          onClick={remove}
        >
          Excluir Projeto
        </button>
      </div>
    </div>
  )
}
