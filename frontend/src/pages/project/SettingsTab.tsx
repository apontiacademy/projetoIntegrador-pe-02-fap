import { btnDanger, cardClass, inputClass, labelClass } from '../../components/ui'
import { useProject } from './useProject'

// A API ainda não tem rotas para editar ou excluir aplicações,
// então esta aba mostra os dados em modo somente leitura.
export default function SettingsTab() {
  const { app } = useProject()

  return (
    <div className="space-y-4">
      <div className={`${cardClass} p-5`}>
        <h2 className="mb-1 text-sm font-semibold">Configurações do projeto</h2>
        <p className="mb-4 text-xs text-slate-500">
          Somente leitura: a edição ainda não está disponível na API do back-end.
        </p>
        <div className="grid gap-4 md:grid-cols-2">
          <div>
            <label className={labelClass}>Branch de Deploy</label>
            <input className={inputClass} value={app.branch} disabled readOnly />
          </div>
          <div>
            <label className={labelClass}>Porta interna</label>
            <input className={inputClass} value={app.internalPort} disabled readOnly />
          </div>
        </div>
      </div>

      <div className="rounded-2xl border border-red-200 bg-red-50 p-5">
        <h2 className="text-sm font-semibold text-red-800">Excluir projeto</h2>
        <p className="mb-3 mt-1 text-xs text-red-700">
          Indisponível por enquanto: a API ainda não tem a rota para excluir aplicações.
        </p>
        <button className={btnDanger} disabled>
          Excluir Projeto
        </button>
      </div>
    </div>
  )
}