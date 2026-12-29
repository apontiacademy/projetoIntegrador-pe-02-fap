import { useEffect, useMemo, useState } from 'react';
import {
  Check,
  GitBranch,
  Globe,
  Lock,
  RefreshCw,
  Search,
} from 'lucide-react';
import { githubService } from '../services/api';

export default function GitHubRepoPicker({ selectedRepo = '', onSelectRepo }) {
  const [repos, setRepos] = useState([]);
  const [loading, setLoading] = useState(true);
  const [fetchError, setFetchError] = useState('');

  const [repoUrl, setRepoUrl] = useState('');
  const [urlError, setUrlError] = useState('');
  const [search, setSearch] = useState('');
  const [selectedOwner, setSelectedOwner] = useState('ALL');

  useEffect(() => {
    let active = true;

    githubService
      .listRepos()
      .then((data) => {
        if (active) setRepos(data);
      })
      .catch((err) => {
        if (active) {
          setFetchError(
            err.response?.data?.message ||
              'Não foi possível carregar os repositórios da conta GitHub.'
          );
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, []);

  const handleRefresh = async () => {
    setLoading(true);
    setFetchError('');
    try {
      const data = await githubService.listRepos();
      setRepos(data);
    } catch (err) {
      setFetchError(
        err.response?.data?.message ||
          'Não foi possível carregar os repositórios da conta GitHub.'
      );
    } finally {
      setLoading(false);
    }
  };

  const owners = useMemo(() => {
    const unique = new Set();
    repos.forEach((repo) => {
      const owner = repo.fullName?.split('/')[0];
      if (owner) unique.add(owner);
    });
    return Array.from(unique);
  }, [repos]);

  const filteredRepos = useMemo(() => {
    const term = search.trim().toLowerCase();

    return repos.filter((repo) => {
      const owner = repo.fullName?.split('/')[0] ?? '';
      const matchesOwner = selectedOwner === 'ALL' || owner === selectedOwner;
      const matchesSearch =
        !term ||
        repo.name?.toLowerCase().includes(term) ||
        repo.fullName?.toLowerCase().includes(term) ||
        repo.language?.toLowerCase().includes(term) ||
        repo.description?.toLowerCase().includes(term);

      return matchesOwner && matchesSearch;
    });
  }, [repos, search, selectedOwner]);

  const handleUrlSubmit = (e) => {
    e.preventDefault();
    setUrlError('');

    const cleaned = repoUrl.trim().replace(/\.git$/, '').replace(/\/$/, '');
    const githubMatch = cleaned.match(/github\.com\/([^/]+\/[^/]+)$/i);
    const shortMatch = cleaned.match(/^([a-zA-Z0-9_.-]+\/[a-zA-Z0-9_.-]+)$/);
    const fullName = githubMatch?.[1] || shortMatch?.[1];

    if (!fullName) {
      setUrlError(
        'Informe uma URL válida do GitHub (ex.: https://github.com/usuario/repo) ou usuario/repo.'
      );
      return;
    }

    const [, repoName] = fullName.split('/');
    onSelectRepo?.({
      name: repoName,
      fullName,
      branch: 'main',
    });
    setRepoUrl('');
  };

  return (
    <section className="rounded-3xl border border-gray-200/90 bg-white p-6 shadow-2xs sm:p-8">
      <div className="flex items-center justify-between gap-3">
        <div>
          <h2 className="text-base font-bold text-gray-900">
            1. Importar Repositório do GitHub
          </h2>
          <p className="mt-0.5 text-xs text-gray-500">
            Pesquise um repositório da sua conta ou cole a URL direta para preencher o formulário.
          </p>
        </div>

        <button
          type="button"
          onClick={handleRefresh}
          disabled={loading}
          className="inline-flex shrink-0 items-center gap-1.5 rounded-full border border-gray-200 px-3.5 py-1.5 text-xs font-semibold text-gray-700 transition hover:bg-gray-100 disabled:opacity-50"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
          Atualizar
        </button>
      </div>

      <form onSubmit={handleUrlSubmit} className="mt-5 flex flex-col gap-2 sm:flex-row">
        <input
          type="text"
          value={repoUrl}
          onChange={(e) => {
            setRepoUrl(e.target.value);
            if (urlError) setUrlError('');
          }}
          placeholder="+ Cole a URL do repositório Git (ex.: https://github.com/usuario/repo)..."
          className="flex-1 rounded-xl border border-gray-200 bg-gray-50/50 px-4 py-2.5 font-mono text-xs text-gray-900 outline-none focus:border-blue-600 focus:bg-white"
        />
        <button
          type="submit"
          disabled={!repoUrl.trim()}
          className="rounded-xl bg-gray-900 px-5 py-2.5 text-xs font-semibold text-white transition hover:bg-gray-800 disabled:opacity-40"
        >
          Importar URL
        </button>
      </form>

      {urlError && (
        <p className="mt-2 text-xs font-medium text-red-600">{urlError}</p>
      )}

      <div className="mt-4 overflow-hidden rounded-2xl border border-gray-200 bg-white">
        <div className="flex flex-col gap-2 border-b border-gray-100 bg-gray-50/70 p-3 sm:flex-row">
          <select
            value={selectedOwner}
            onChange={(e) => setSelectedOwner(e.target.value)}
            aria-label="Filtrar por conta GitHub"
            className="rounded-xl border border-gray-200 bg-white px-3 py-2 text-xs font-medium text-gray-700 outline-none focus:border-blue-600 sm:w-48"
          >
            <option value="ALL">Todas as contas</option>
            {owners.map((owner) => (
              <option key={owner} value={owner}>
                {owner}
              </option>
            ))}
          </select>

          <div className="relative flex-1">
            <Search className="pointer-events-none absolute top-2.5 left-3.5 h-3.5 w-3.5 text-gray-400" />
            <input
              type="search"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Pesquisar repositório..."
              aria-label="Pesquisar repositórios"
              className="w-full rounded-xl border border-gray-200 bg-white py-2 pr-3 pl-9 text-xs text-gray-900 outline-none focus:border-blue-600"
            />
          </div>
        </div>

        {loading ? (
          <div className="space-y-2.5 p-4">
            {[1, 2, 3].map((item) => (
              <div
                key={item}
                className="h-14 animate-pulse rounded-xl bg-gray-100"
              />
            ))}
          </div>
        ) : fetchError ? (
          <div className="p-6 text-center">
            <p className="text-xs font-medium text-red-600">{fetchError}</p>
            <p className="mt-1 text-xs text-gray-400">
              Você ainda pode preencher o repositório manualmente abaixo.
            </p>
            <button
              type="button"
              onClick={handleRefresh}
              className="mt-3 rounded-full border border-gray-200 px-4 py-1.5 text-xs font-semibold text-gray-700 hover:bg-gray-100"
            >
              Tentar novamente
            </button>
          </div>
        ) : filteredRepos.length === 0 ? (
          <p className="p-6 text-center text-xs text-gray-500">
            Nenhum repositório encontrado{search ? ` para "${search}"` : ''}.
          </p>
        ) : (
          <ul className="max-h-72 divide-y divide-gray-100 overflow-y-auto">
            {filteredRepos.map((repo) => {
              const isSelected =
                selectedRepo.trim().toLowerCase() ===
                String(repo.fullName || '').toLowerCase();

              return (
                <li
                  key={repo.id}
                  className={`flex items-center justify-between gap-4 px-4 py-3 transition ${
                    isSelected ? 'bg-blue-50/50' : 'hover:bg-gray-50/70'
                  }`}
                >
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      {repo.privateRepo ? (
                        <Lock className="h-3.5 w-3.5 shrink-0 text-gray-400" />
                      ) : (
                        <Globe className="h-3.5 w-3.5 shrink-0 text-gray-400" />
                      )}
                      <span className="truncate text-sm font-bold text-gray-900">
                        {repo.name}
                      </span>
                      {repo.privateRepo && (
                        <span className="rounded-full bg-gray-100 px-2 py-0.5 text-[10px] font-semibold text-gray-600">
                          Privado
                        </span>
                      )}
                    </div>

                    <div className="mt-1 flex flex-wrap items-center gap-2 text-xs text-gray-500">
                      <span className="font-mono text-[11px]">{repo.fullName}</span>
                      <span className="inline-flex items-center gap-1 rounded bg-gray-100 px-1.5 py-0.5 font-mono text-[11px] text-gray-700">
                        <GitBranch className="h-3 w-3" />
                        {repo.defaultBranch || 'main'}
                      </span>
                      {repo.language && (
                        <span className="text-[11px] text-gray-400">
                          · {repo.language}
                        </span>
                      )}
                    </div>
                  </div>

                  <button
                    type="button"
                    onClick={() =>
                      onSelectRepo?.({
                        name: repo.name,
                        fullName: repo.fullName,
                        branch: repo.defaultBranch || 'main',
                      })
                    }
                    className={`inline-flex shrink-0 items-center gap-1 rounded-full px-4 py-1.5 text-xs font-semibold transition ${
                      isSelected
                        ? 'bg-blue-600 text-white hover:bg-blue-700'
                        : 'bg-gray-900 text-white hover:bg-gray-800'
                    }`}
                  >
                    {isSelected ? (
                      <>
                        <Check className="h-3.5 w-3.5" />
                        Selecionado
                      </>
                    ) : (
                      'Import'
                    )}
                  </button>
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </section>
  );
}

