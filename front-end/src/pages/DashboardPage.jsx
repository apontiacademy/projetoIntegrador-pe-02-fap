import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import {
  ExternalLink,
  FolderGit2,
  GitBranch,
  Play,
  Plus,
  Search,
  Settings2,
} from 'lucide-react';
import Navbar from '../components/Navbar';
import StatusBadge from '../components/StatusBadge';
import { applicationService } from '../services/api';
import { getDeploymentDiagnostic } from '../utils/deploymentDiagnostics';
import { startDashboardTour } from '../utils/productTour';

const IN_PROGRESS = ['Em fila', 'Buildando', 'Publicando'];

export default function DashboardPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const [apps, setApps] = useState([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState('');
  const [deployingId, setDeployingId] = useState(null);
  const quickDeployLock = useRef(false);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('Todos');

  const fetchApps = async () => {
    try {
      const data = await applicationService.getAll();
      setApps(data);
      setLoadError('');
    } catch {
      setLoadError('Não foi possível consultar os projetos. Atualize e tente novamente.');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const data = await applicationService.getAll();
        if (!cancelled) {
          setApps(data);
          setLoadError('');
        }
      } catch {
        if (!cancelled) setLoadError('Não foi possível consultar os projetos. Atualize e tente novamente.');
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    const hasRunning = apps.some((a) => IN_PROGRESS.includes(a.status));
    if (!hasRunning) return;
    const timer = setInterval(fetchApps, 3000);
    return () => clearInterval(timer);
  }, [apps]);

  useEffect(() => {
    if (loading) return;
    const forceTour = searchParams.get('tour') === '1';
    if (forceTour) {
      setSearchParams({}, { replace: true });
    }
    const timer = setTimeout(() => {
      startDashboardTour({ force: forceTour });
    }, 350);
    return () => clearTimeout(timer);
  }, [loading, searchParams, setSearchParams]);

  const handleQuickDeploy = async (id) => {
    if (quickDeployLock.current) return;
    quickDeployLock.current = true;
    setDeployingId(id);
    try {
      await applicationService.triggerDeploy(id);
      navigate(`/projects/${id}`);
    } catch {
      navigate(`/projects/${id}`, { state: { deploymentWarning: true } });
    } finally {
      quickDeployLock.current = false;
      setDeployingId(null);
    }
  };

  const filteredApps = apps.filter((app) => {
    const matchesSearch =
      app.name.toLowerCase().includes(search.toLowerCase()) ||
      `${app.repoOwner}/${app.repoName}`.toLowerCase().includes(search.toLowerCase());

    if (statusFilter === 'Todos') return matchesSearch;
    if (statusFilter === 'Em andamento') return matchesSearch && IN_PROGRESS.includes(app.status);
    return matchesSearch && app.status === statusFilter;
  });

  return (
    <div className="min-h-screen bg-[#FAFAFA] pb-16">
      <Navbar />

      <main className="mx-auto max-w-6xl px-4 pt-10">
        <div>
          <div className="mb-2 inline-flex items-center gap-2 rounded-full border border-gray-200 bg-white px-3 py-1 text-[11px] font-semibold tracking-wider text-gray-500 uppercase">
            <span className="h-1.5 w-1.5 rounded-full bg-blue-600" />
            PAINEL DE INFRAESTRUTURA
          </div>
          <h1 className="text-3xl font-extrabold tracking-tight text-gray-900">Projetos</h1>
          <p className="mt-1 text-sm text-gray-500">
            Gerencie deploys automatizados, variáveis criptografadas e containers na VPS local.
          </p>
        </div>

        <div
          data-tour="search-filters"
          className="mt-8 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between"
        >
          <div className="relative w-full sm:max-w-xs">
            <Search className="pointer-events-none absolute top-2.5 left-3.5 h-4 w-4 text-gray-400" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Buscar projeto ou repositório..."
              className="w-full rounded-full border border-gray-200 bg-white py-2 pr-4 pl-10 text-sm text-gray-900 outline-none focus:border-blue-600"
            />
          </div>

          <div className="flex flex-wrap gap-1.5">
            {['Todos', 'Online', 'Parada', 'Em andamento', 'Erro'].map((tab) => (
              <button
                key={tab}
                onClick={() => setStatusFilter(tab)}
                className={`rounded-full px-4 py-1.5 text-xs font-semibold transition ${
                  statusFilter === tab
                    ? 'bg-gray-900 text-white'
                    : 'border border-gray-200 bg-white text-gray-600 hover:bg-gray-100'
                }`}
              >
                {tab}
              </button>
            ))}
          </div>
        </div>

        {loadError && (
          <div role="alert" className="mt-6 rounded-2xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-900 dark:text-amber-200">
            {loadError} <button type="button" onClick={fetchApps} className="font-semibold underline">Atualizar projetos</button>
          </div>
        )}
        {loading ? (
          <div className="mt-8 rounded-3xl border border-gray-200 bg-white p-12 text-center text-sm text-gray-500">
            Carregando aplicações...
          </div>
        ) : loadError && apps.length === 0 ? null : apps.length === 0 ? (
          <div className="mt-8 rounded-3xl border border-dashed border-gray-300 bg-white p-14 text-center">
            <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl bg-blue-50 text-blue-600">
              <FolderGit2 className="h-6 w-6" />
            </div>
            <h3 className="mt-4 text-lg font-bold text-gray-900">
              Nenhum projeto cadastrado ainda
            </h3>
            <p className="mx-auto mt-1 max-w-md text-sm text-gray-500">
              Conecte seu primeiro repositório do GitHub com Dockerfile para publicar
              automaticamente na VPS simulada.
            </p>
            <Link
              to="/projects/new"
              className="mt-6 inline-flex items-center gap-2 rounded-full bg-gray-900 px-6 py-2.5 text-sm font-semibold text-white transition hover:bg-gray-800"
            >
              <Plus className="h-4 w-4" />
              Cadastrar Primeiro Projeto
            </Link>
          </div>
        ) : (
          <div className="mt-6 overflow-hidden rounded-3xl border border-gray-200/90 bg-white shadow-2xs">
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <thead className="border-b border-gray-100 bg-gray-50/70 text-xs font-semibold tracking-wider text-gray-500 uppercase">
                  <tr>
                    <th className="px-6 py-4">Projeto</th>
                    <th className="px-6 py-4">Status Atual</th>
                    <th className="px-6 py-4">Endereço de Acesso</th>
                    <th className="px-6 py-4">Último Deploy</th>
                    <th className="px-6 py-4 text-right">Ações Rápidas</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-gray-100">
                  {filteredApps.map((app) => {
                    const isRunning = IN_PROGRESS.includes(app.status);
                    const appUrl = `http://localhost:${app.externalPort}`;
                    const failure = app.status === 'Erro' ? getDeploymentDiagnostic(app.deployments?.[0]?.status === 'Erro' ? app.deployments[0] : null) : null;

                    return (
                      <tr key={app.id} className="transition hover:bg-gray-50/60">
                        <td className="px-6 py-4">
                          <Link
                            to={`/projects/${app.id}`}
                            className="font-bold text-gray-900 hover:text-blue-600"
                          >
                            {app.name}
                          </Link>
                          <div className="mt-1 flex items-center gap-2 text-xs text-gray-500">
                            <span>
                              {app.repoOwner}/{app.repoName}
                            </span>
                            <span className="inline-flex items-center gap-1 rounded bg-gray-100 px-1.5 py-0.5 font-mono text-[11px] text-gray-700">
                              <GitBranch className="h-3 w-3" />
                              {app.branch}
                            </span>
                          </div>
                        </td>

                        <td className="px-6 py-4">
                          <StatusBadge status={app.status} />
                          {failure && (
                            <Link to={`/projects/${app.id}`} className="mt-2 block max-w-[220px] text-xs font-medium leading-snug text-red-700 hover:underline">
                              {app.deploymentsLoadError ? 'Diagnóstico indisponível. Tentar consultar' : failure.title}
                            </Link>
                          )}
                        </td>

                        <td className="px-6 py-4 font-mono text-xs">
                          {app.status === 'Online' ? (
                            <a
                              href={appUrl}
                              target="_blank"
                              rel="noreferrer"
                              className="inline-flex items-center gap-1 font-medium text-blue-600 hover:underline"
                            >
                              {appUrl}
                              <ExternalLink className="h-3 w-3" />
                            </a>
                          ) : (
                            <span className="text-gray-400">{appUrl}</span>
                          )}
                        </td>

                        <td className="px-6 py-4 text-xs text-gray-500">
                          {app.lastDeployTag ? (
                            <div>
                              <span className="break-all font-mono font-semibold text-gray-800">
                                {app.lastDeployTag}
                              </span>
                              <div className="text-[11px] text-gray-400">{app.lastDeployAt}</div>
                            </div>
                          ) : (
                            <span>—</span>
                          )}
                        </td>

                        <td className="px-6 py-4">
                          <div className="flex items-center justify-end gap-2">
                            <button
                              onClick={() => handleQuickDeploy(app.id)}
                              disabled={isRunning || deployingId !== null || app.status === 'Erro'}
                              title={app.status === 'Erro' ? 'Consulte o diagnóstico antes de fazer outro deploy' : 'Fazer Deploy'}
                              className="inline-flex items-center gap-1 rounded-full bg-gray-900 px-3.5 py-1.5 text-xs font-semibold text-white transition hover:bg-gray-800 disabled:opacity-40"
                            >
                              <Play className="h-3 w-3" />
                              Deploy
                            </button>
                            <Link
                              to={`/projects/${app.id}`}
                              className="inline-flex items-center gap-1 rounded-full border border-gray-200 bg-white px-3.5 py-1.5 text-xs font-semibold text-gray-700 transition hover:bg-gray-100"
                            >
                              <Settings2 className="h-3.5 w-3.5" />
                              {app.status === 'Erro' ? 'Ver diagnóstico' : 'Gerenciar'}
                            </Link>
                            {app.status === 'Online' && (
                              <a
                                href={appUrl}
                                target="_blank"
                                rel="noreferrer"
                                title="Abrir App"
                                className="rounded-full border border-gray-200 p-1.5 text-gray-600 transition hover:bg-gray-100 hover:text-blue-600"
                              >
                                <ExternalLink className="h-3.5 w-3.5" />
                              </a>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </div>
        )}
      </main>
    </div>
  );
}