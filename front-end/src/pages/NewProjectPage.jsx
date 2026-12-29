import { useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, Play, Plus, Save, Trash2 } from 'lucide-react';
import GitHubRepoPicker from '../components/GitHubRepoPicker';
import Navbar from '../components/Navbar';
import { applicationService } from '../services/api';

export default function NewProjectPage() {
  const navigate = useNavigate();
  const configSectionRef = useRef(null);

  const [name, setName] = useState('');
  const [repo, setRepo] = useState('');
  const [branch, setBranch] = useState('main');
  const [workflowFile, setWorkflowFile] = useState('deploy.yml');
  const [internalPort, setInternalPort] = useState('3000');
  const [envVars, setEnvVars] = useState([{ key: '', value: '' }]);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');
  const [importedNotice, setImportedNotice] = useState('');

  const handleSelectRepo = (selected) => {
    setName(selected.name || '');
    setRepo(selected.fullName || '');
    setBranch(selected.branch || 'main');
    setError('');
    setImportedNotice(
      `Repositório ${selected.fullName} selecionado. Confira os dados abaixo para concluir.`
    );
    configSectionRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };

  const addEnvRow = () => setEnvVars([...envVars, { key: '', value: '' }]);
  const removeEnvRow = (index) => setEnvVars(envVars.filter((_, i) => i !== index));
  const updateEnvRow = (index, field, val) => {
    const updated = [...envVars];
    updated[index][field] = val;
    setEnvVars(updated);
  };

  const handleSave = async (shouldDeploy) => {
    setError('');
    const parts = repo.trim().split('/');
    if (!name.trim() || parts.length !== 2 || !parts[0] || !parts[1]) {
      setError('Preencha o nome e o repositório no formato organizacao/repositorio.');
      return;
    }

    setSubmitting(true);
    try {
      const validEnvs = envVars.filter((v) => v.key.trim() && v.value.trim());
      const created = await applicationService.create({
        name: name.trim(),
        repoOwner: parts[0].trim(),
        repoName: parts[1].trim(),
        branch: branch.trim() || 'main',
        workflowFile: workflowFile.trim() || 'deploy.yml',
        internalPort: Number(internalPort) || 3000,
        envVariables: validEnvs,
      });

      if (shouldDeploy) {
        try {
          await applicationService.triggerDeploy(created.id);
        } catch {
          // The project was already saved; show its diagnostics instead of
          // leaving the form open for a duplicate creation attempt.
          navigate(`/projects/${created.id}`, { state: { deploymentWarning: true } });
          return;
        }
      }
      navigate(`/projects/${created.id}`);
    } catch (err) {
      setError(err.response?.data?.message || err.message || 'Erro ao salvar projeto.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="min-h-screen bg-[#FAFAFA] pb-16">
      <Navbar />

      <main className="mx-auto max-w-3xl px-4 pt-10">
        <Link
          to="/"
          className="inline-flex items-center gap-1.5 text-xs font-semibold text-gray-500 transition hover:text-gray-900"
        >
          <ArrowLeft className="h-3.5 w-3.5" />
          Voltar para Projetos
        </Link>

        <div className="mt-4">
          <h1 className="text-3xl font-extrabold tracking-tight text-gray-900">
            Novo Projeto para Deploy
          </h1>
          <p className="mt-1 text-sm text-gray-500">
            Conecte um repositório GitHub com Dockerfile para publicação automatizada na VPS local.
          </p>
        </div>

        {error && (
          <div className="mt-6 rounded-2xl border border-red-200 bg-red-50 px-4 py-3 text-xs font-medium text-red-700">
            {error}
          </div>
        )}

        {importedNotice && (
          <div className="mt-6 flex items-center gap-2 rounded-2xl border border-blue-200 bg-blue-50 px-4 py-3 text-xs font-medium text-blue-700">
            <CheckCircle2 className="h-4 w-4 shrink-0" />
            <span>{importedNotice}</span>
          </div>
        )}

        <div className="mt-6 space-y-6">
          <GitHubRepoPicker
            selectedRepo={repo}
            onSelectRepo={handleSelectRepo}
          />

          <section
            ref={configSectionRef}
            className="rounded-3xl border border-gray-200/90 bg-white p-6 shadow-2xs sm:p-8"
          >
            <h2 className="text-base font-bold text-gray-900">
              2. Configuração do Repositório
            </h2>
            <div className="mt-5 grid gap-5 sm:grid-cols-2">
              <div className="sm:col-span-2">
                <label className="mb-1.5 block text-xs font-semibold text-gray-700">
                  Nome do Projeto *
                </label>
                <input
                  type="text"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Ex: API Pagamentos TeraFast"
                  className="w-full rounded-xl border border-gray-200 bg-gray-50/50 px-4 py-2.5 text-sm outline-none focus:border-blue-600 focus:bg-white"
                />
              </div>

              <div className="sm:col-span-2">
                <label className="mb-1.5 block text-xs font-semibold text-gray-700">
                  Repositório GitHub (organizacao/repositorio) *
                </label>
                <input
                  type="text"
                  value={repo}
                  onChange={(e) => setRepo(e.target.value)}
                  placeholder="terafast/minha-api"
                  className="w-full rounded-xl border border-gray-200 bg-gray-50/50 px-4 py-2.5 font-mono text-sm outline-none focus:border-blue-600 focus:bg-white"
                />
              </div>

              <div>
                <label className="mb-1.5 block text-xs font-semibold text-gray-700">
                  Branch de Deploy *
                </label>
                <input
                  type="text"
                  value={branch}
                  onChange={(e) => setBranch(e.target.value)}
                  className="w-full rounded-xl border border-gray-200 bg-gray-50/50 px-4 py-2.5 font-mono text-sm outline-none focus:border-blue-600 focus:bg-white"
                />
              </div>

              <div>
                <label className="mb-1.5 block text-xs font-semibold text-gray-700">
                  Arquivo de Workflow *
                </label>
                <input
                  type="text"
                  value={workflowFile}
                  onChange={(e) => setWorkflowFile(e.target.value)}
                  className="w-full rounded-xl border border-gray-200 bg-gray-50/50 px-4 py-2.5 font-mono text-sm outline-none focus:border-blue-600 focus:bg-white"
                />
              </div>

              <div className="sm:col-span-2">
                <label className="mb-1.5 block text-xs font-semibold text-gray-700">
                  Porta Interna do Container *
                </label>
                <input
                  type="number"
                  value={internalPort}
                  onChange={(e) => setInternalPort(e.target.value)}
                  placeholder="3000 ou 8080"
                  className="w-full rounded-xl border border-gray-200 bg-gray-50/50 px-4 py-2.5 font-mono text-sm outline-none focus:border-blue-600 focus:bg-white"
                />
                <p className="mt-1 text-xs text-gray-400">
                  A porta externa (faixa 4000–4020) será alocada automaticamente pela plataforma.
                </p>
              </div>
            </div>
          </section>

          <section className="rounded-3xl border border-gray-200/90 bg-white p-6 shadow-2xs sm:p-8">
            <div className="flex items-center justify-between">
              <div>
                <h2 className="text-base font-bold text-gray-900">
                  3. Variáveis de Ambiente Iniciais (Opcional)
                </h2>
                <p className="mt-0.5 text-xs text-gray-500">
                  Salvas criptografadas com AES-256-GCM e injetadas via SFTP (.env chmod 600).
                </p>
              </div>
              <button
                type="button"
                onClick={addEnvRow}
                className="inline-flex items-center gap-1 rounded-full border border-gray-200 px-3.5 py-1.5 text-xs font-semibold text-gray-700 transition hover:bg-gray-100"
              >
                <Plus className="h-3.5 w-3.5" />
                Adicionar Variável
              </button>
            </div>

            <div className="mt-4 space-y-3">
              {envVars.map((item, idx) => (
                <div key={idx} className="flex gap-2">
                  <input
                    type="text"
                    placeholder="CHAVE"
                    value={item.key}
                    onChange={(e) => updateEnvRow(idx, 'key', e.target.value.toUpperCase())}
                    className="w-2/5 rounded-xl border border-gray-200 bg-gray-50/50 px-3.5 py-2 font-mono text-xs outline-none focus:border-blue-600 focus:bg-white"
                  />
                  <input
                    type="text"
                    placeholder="VALOR"
                    value={item.value}
                    onChange={(e) => updateEnvRow(idx, 'value', e.target.value)}
                    className="w-3/5 rounded-xl border border-gray-200 bg-gray-50/50 px-3.5 py-2 font-mono text-xs outline-none focus:border-blue-600 focus:bg-white"
                  />
                  {envVars.length > 1 && (
                    <button
                      type="button"
                      onClick={() => removeEnvRow(idx)}
                      className="rounded-xl border border-gray-200 px-2.5 text-gray-400 hover:bg-red-50 hover:text-red-600"
                    >
                      <Trash2 className="h-4 w-4" />
                    </button>
                  )}
                </div>
              ))}
            </div>
          </section>

          <div className="flex flex-col-reverse justify-end gap-3 sm:flex-row">
            <button
              type="button"
              disabled={submitting}
              onClick={() => handleSave(false)}
              className="inline-flex items-center justify-center gap-2 rounded-full border border-gray-300 bg-white px-6 py-3 text-sm font-semibold text-gray-800 transition hover:bg-gray-100 disabled:opacity-50"
            >
              <Save className="h-4 w-4" />
              Salvar Projeto
            </button>
            <button
              type="button"
              disabled={submitting}
              onClick={() => handleSave(true)}
              className="inline-flex items-center justify-center gap-2 rounded-full bg-gray-900 px-6 py-3 text-sm font-semibold text-white transition hover:bg-gray-800 disabled:opacity-50"
            >
              <Play className="h-4 w-4" />
              Salvar e Fazer Deploy
            </button>
          </div>
        </div>
      </main>
    </div>
  );
}
