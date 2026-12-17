import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { api } from '../api'
import { ApiError, GITHUB_LOGIN_URL } from '../api/http'
import { btnOutline, btnPrimary, cardClass, inputClass, labelClass } from '../components/ui'
import type { GitHubRepository } from '../types'
import { errorMessage, slugify } from '../utils'

interface EnvPair {
  key: string
  value: string
}

export default function NewProjectPage() {
  const navigate = useNavigate()
  const [name, setName] = useState('')
  const [repository, setRepository] = useState('')
  const [branch, setBranch] = useState('main')
  const [workflowFile, setWorkflowFile] = useState('deployment.yml')
  const [internalPort, setInternalPort] = useState('')
  const [envVars, setEnvVars] = useState<EnvPair[]>([{ key: '', value: '' }])
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  // null = carregando
  const [repositories, setRepositories] = useState<GitHubRepository[] | null>(null)
  const [repositoriesError, setRepositoriesError] = useState<string | null>(null)

  const slug = slugify(name)

  useEffect(() => {
    api
      .listRepositories()
      .then(setRepositories)
      .catch((e: unknown) => {
        setRepositories([])
        setRepositoriesError(
          e instanceof ApiError && e.status === 409
            ? 'Entre com o GitHub para ver seus repositórios.'
            : `Não foi possível listar os repositórios: ${errorMessage(e)}`,
        )
      })
  }, [])

  function selectRepository(fullName: string) {
    setRepository(fullName)
    const selected = repositories?.find((r) => r.fullName === fullName)
    if (selected) setBranch(selected.defaultBranch)
  }

  function updateVar(index: number, field: 'key' | 'value', value: string) {
    setEnvVars((list) => list.map((v, i) => (i === index ? { ...v, [field]: value } : v)))
  }

  function validate(): string | null {
    if (!name.trim() || !slug) return 'Informe o nome do projeto.'
    if (!/^[\w.-]+\/[\w.-]+$/.test(repository.trim()))
      return 'Selecione o repositório.'
    if (!branch.trim()) return 'Informe a branch de deploy.'
    if (!workflowFile.trim()) return 'Informe o arquivo de workflow.'
    const port = Number(internalPort)
    if (!Number.isInteger(port) || port < 1 || port > 65535) return 'Porta interna inválida.'
    return null
  }

  async function submit(deployNow: boolean) {
    const validationError = validate()
    if (validationError) {
      setError(validationError)
      return
    }

    const [repoOwner, repoName] = repository.trim().split('/')
    setSaving(true)
    setError(null)

    const created = await api
      .createApplication({
        name: name.trim(),
        slug,
        repoOwner,
        repoName,
        branch: branch.trim(),
        workflowFile: workflowFile.trim(),
        internalPort: Number(internalPort),
      })
      .catch((e: unknown) => {
        setError(errorMessage(e))
        return null
      })

    if (!created) {
      setSaving(false)
      return
    }

    // O projeto já existe: problemas nas etapas seguintes viram avisos.
    const warnings: string[] = []

    for (const v of envVars.filter((item) => item.key.trim())) {
      try {
        await api.saveEnv(created.id, v.key.trim(), v.value)
      } catch (e) {
        warnings.push(`Variável ${v.key.trim()}: ${errorMessage(e)}`)
      }
    }

    if (deployNow) {
      try {
        await api.startDeploy(created.id)
      } catch (e) {
        warnings.push(`Deploy: ${errorMessage(e)}`)
      }
    }

    setSaving(false)
    if (warnings.length > 0) {
      window.alert(`Projeto criado, mas houve problemas:\n${warnings.join('\n')}`)
    }
    navigate(`/projetos/${created.id}`)
  }

  return (
    <div>
      <p className="text-xs text-slate-500">
        <Link to="/projetos" className="hover:underline">Projetos</Link> / Novo Projeto
      </p>
      <h1 className="mb-5 text-2xl font-semibold">Novo Projeto</h1>

      {error && (
        <div className="mb-4 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </div>
      )}

      <div className={`${cardClass} mb-4 p-5`}>
        <h2 className="mb-4 text-sm font-semibold">1. Configuração do Repositório</h2>
        <div className="grid gap-4 md:grid-cols-2">
          <div>
            <label className={labelClass}>Nome do Projeto *</label>
            <input
              className={inputClass}
              placeholder="API Clientes"
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
            <p className="mt-1 text-xs text-slate-500">Slug gerado: {slug || '—'}</p>
          </div>
          <div>
            <label className={labelClass}>Repositório GitHub *</label>
            <select
              className={`${inputClass} [color-scheme:dark]`}
              value={repository}
              disabled={!repositories?.length}
              onChange={(e) => selectRepository(e.target.value)}
            >
              <option value="">
                {repositories === null ? 'Carregando…' : 'Selecione um repositório'}
              </option>
              {repositories?.map((r) => (
                <option key={r.fullName} value={r.fullName}>
                  {r.fullName}
                  {r.isPrivate ? ' (privado)' : ''}
                </option>
              ))}
            </select>
            {repositoriesError && (
              <p className="mt-1 text-xs text-slate-500">
                {repositoriesError}{' '}
                <a href={GITHUB_LOGIN_URL} className="underline">Conectar GitHub</a>
              </p>
            )}
          </div>
          <div>
            <label className={labelClass}>Branch de Deploy *</label>
            <input className={inputClass} value={branch} onChange={(e) => setBranch(e.target.value)} />
          </div>
          <div>
            <label className={labelClass}>Arquivo de Workflow *</label>
            <input
              className={inputClass}
              value={workflowFile}
              onChange={(e) => setWorkflowFile(e.target.value)}
            />
            <p className="mt-1 text-xs text-slate-500">
              No primeiro deploy, o Terabits cria o arquivo no repositório se ele não existir.
            </p>
          </div>
          <div>
            <label className={labelClass}>Porta Interna do Container *</label>
            <input
              className={inputClass}
              placeholder="3000 ou 8080"
              value={internalPort}
              onChange={(e) => setInternalPort(e.target.value)}
            />
            <p className="mt-1 text-xs text-slate-500">
              A porta externa (4000 a 4020) é alocada automaticamente.
            </p>
          </div>
        </div>
      </div>

      <div className={`${cardClass} mb-4 p-5`}>
        <h2 className="mb-4 text-sm font-semibold">
          2. Variáveis de Ambiente Iniciais{' '}
          <span className="font-normal text-slate-500">(opcional)</span>
        </h2>
        <div className="space-y-2">
          {envVars.map((v, index) => (
            <div key={index} className="flex gap-2">
              <input
                className={inputClass}
                placeholder="CHAVE"
                value={v.key}
                onChange={(e) => updateVar(index, 'key', e.target.value)}
              />
              <input
                className={inputClass}
                type="password"
                placeholder="VALOR"
                value={v.value}
                onChange={(e) => updateVar(index, 'value', e.target.value)}
              />
              {envVars.length > 1 && (
                <button
                  className={btnOutline}
                  onClick={() => setEnvVars((l) => l.filter((_, i) => i !== index))}
                >
                  Remover
                </button>
              )}
            </div>
          ))}
        </div>
        <button
          className={`${btnOutline} mt-3`}
          onClick={() => setEnvVars((l) => [...l, { key: '', value: '' }])}
        >
          + Adicionar Variável
        </button>
      </div>

      <div className="flex justify-end gap-2">
        <button className={btnOutline} disabled={saving} onClick={() => submit(false)}>
          Salvar Projeto
        </button>
        <button className={btnPrimary} disabled={saving} onClick={() => submit(true)}>
          Salvar e Fazer Deploy
        </button>
      </div>
    </div>
  )
}