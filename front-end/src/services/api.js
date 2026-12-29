import axios from 'axios';

const USE_MOCK = import.meta.env.VITE_USE_MOCK === 'true';

const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL || '/api',
  headers: { 'Content-Type': 'application/json' },
});

const APP_STATUS_MAP = {
  CREATED: { label: 'Não publicado', step: 0 },
  PENDING: { label: 'Em fila', step: 1 },
  QUEUED: { label: 'Em fila', step: 1 },
  BUILDING: { label: 'Buildando', step: 2 },
  RUNNING: { label: 'Buildando', step: 2 },
  DEPLOYING: { label: 'Publicando', step: 4 },
  ONLINE: { label: 'Online', step: 5 },
  STOPPED: { label: 'Parada', step: 0 },
  FAILED: { label: 'Erro', step: 0 },
  ERROR: { label: 'Erro', step: 0 },
};

function formatDate(iso) {
  if (!iso) return null;
  const dt = new Date(iso);
  return Number.isNaN(dt.getTime()) ? String(iso) : dt.toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' });
}

function normalizeDeployment(d, isLatestOnline) {
  const raw = String(d.status || '').toUpperCase();
  let status = d.status || 'Em andamento';
  if (raw === 'SUCCEEDED' || raw === 'SUCCESS') {
    status = isLatestOnline ? 'Online' : 'Concluído';
  } else if (raw === 'RUNNING' || raw === 'PENDING' || raw === 'QUEUED' || raw === 'ROLLBACK') {
    status = 'Em andamento';
  } else if (raw === 'FAILED' || raw === 'ERROR') {
    status = 'Erro';
  } else if (raw === 'CANCELLED') {
    status = 'Cancelado';
  }
  return {
    ...d,
    status,
    isRollback: Boolean(d.isRollback ?? d.rollback),
    startedAt: formatDate(d.startedAt),
    finishedAt: formatDate(d.finishedAt),
  };
}

function normalizeApp(app, envVariables = [], deployments = [], collectionErrors = {}) {
  const [splitOwner = '', splitName = ''] = String(app.repoFullName || '').split('/');
  const mapped = APP_STATUS_MAP[String(app.status || '').toUpperCase()] || {
    label: app.status || 'Não publicado',
    step: 0,
  };
  let onlineAssigned = false;
  const normalizedDeploys = (deployments || []).map((d) => {
    const raw = String(d.status || '').toUpperCase();
    const isOnline =
      mapped.label === 'Online' && !onlineAssigned && (raw === 'SUCCEEDED' || raw === 'SUCCESS');
    if (isOnline) onlineAssigned = true;
    return normalizeDeployment(d, isOnline);
  });
  const latest = normalizedDeploys[0] || null;
  return {
    ...app,
    repoOwner: app.repoOwner || splitOwner,
    repoName: app.repoName || splitName,
    status: mapped.label,
    currentStep: mapped.step,
    lastDeployTag: app.lastDeployTag || latest?.imageTag || null,
    lastDeployAt: app.lastDeployAt || latest?.finishedAt || latest?.startedAt || null,
    envVariables: Array.isArray(envVariables) ? envVariables : [],
    deployments: normalizedDeploys,
    ...collectionErrors,
  };
}

// Preserve the difference between a successful empty collection and an unavailable one.
async function readCollection(path) {
  try {
    const { data } = await api.get(path, { timeout: 15000 });
    if (!Array.isArray(data)) throw new Error('Resposta de coleção inválida.');
    return { data, failed: false };
  } catch {
    return { data: [], failed: true };
  }
}

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('terabits_token');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

api.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401 && !USE_MOCK) {
      localStorage.removeItem('terabits_token');
      localStorage.removeItem('terabits_user');
      window.location.href = '/login';
    }
    return Promise.reject(error);
  }
);

// --- SIMULADOR LOCAL (Ativo enquanto VITE_USE_MOCK=true) ---
const STORAGE_KEY = 'terabits_mock_apps';

const initialMockApps = [
  {
    id: 1,
    name: 'API Clientes FullFast',
    slug: 'api-clientes-fullfast',
    repoOwner: 'fullfast',
    repoName: 'api-clientes',
    branch: 'main',
    workflowFile: 'deploy.yml',
    internalPort: 3000,
    externalPort: 4001,
    status: 'Online',
    currentStep: 5,
    lastDeployTag: 'deploy-12',
    lastDeployAt: '2026-11-30 14:20',
    envVariables: [
      { id: 101, key: 'DATABASE_URL' },
      { id: 102, key: 'JWT_SECRET' },
    ],
    deployments: [
      {
        id: 12,
        imageTag: 'deploy-12',
        status: 'Online',
        isRollback: false,
        triggeredBy: 'Carlos Eduardo',
        startedAt: '2026-11-30 14:18',
        finishedAt: '2026-11-30 14:20',
      },
      {
        id: 11,
        imageTag: 'deploy-11',
        status: 'Concluído',
        isRollback: false,
        triggeredBy: 'Carlos Eduardo',
        startedAt: '2026-11-29 18:05',
        finishedAt: '2026-11-29 18:07',
      },
    ],
  },
];

function loadMockApps() {
  const saved = localStorage.getItem(STORAGE_KEY);
  if (!saved) {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(initialMockApps));
    return initialMockApps;
  }
  return JSON.parse(saved);
}

function saveMockApps(apps) {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(apps));
}

const delay = (ms = 250) => new Promise((res) => setTimeout(res, ms));

export const authService = {
  async login(email, password) {
    if (USE_MOCK) {
      await delay(300);
      if (!email || !password) throw new Error('Informe e-mail e senha.');
      const user = { id: 1, name: 'Carlos Eduardo', email };
      const token = 'mock-jwt-fullfast-2026';
      localStorage.setItem('terabits_token', token);
      localStorage.setItem('terabits_user', JSON.stringify(user));
      return { token, user };
    }
    const { data } = await api.post('/auth/login', { email, password });
    localStorage.setItem('terabits_token', data.token);
    localStorage.setItem('terabits_user', JSON.stringify(data.user));
    return data;
  },
};

export const applicationService = {
  async getAll() {
    if (USE_MOCK) {
      await delay(200);
      return loadMockApps();
    }
    const { data } = await api.get('/applications', { timeout: 15000 });
    if (!Array.isArray(data)) throw new Error('Resposta de projetos inválida.');
    // ApplicationResponse does not contain deployment metadata. Fetch history
    // only for failed projects to surface the diagnostic in the error filter.
    return Promise.all(data.map(async (app) => {
      if (!['FAILED', 'ERROR'].includes(String(app.status).toUpperCase())) return normalizeApp(app);
      const history = await readCollection(`/applications/${app.id}/deployments`);
      return normalizeApp(app, [], history.data, { deploymentsLoadError: history.failed });
    }));
  },

  async getById(id) {
    if (USE_MOCK) {
      await delay(150);
      const app = loadMockApps().find((a) => a.id === Number(id));
      if (!app) throw new Error('Projeto não encontrado');
      return app;
    }
    const [appRes, envRes, depRes] = await Promise.all([
      api.get(`/applications/${id}`, { timeout: 15000 }),
      readCollection(`/applications/${id}/env`),
      readCollection(`/applications/${id}/deployments`),
    ]);
    return normalizeApp(appRes.data, envRes.data, depRes.data, {
      envLoadError: envRes.failed,
      deploymentsLoadError: depRes.failed,
    });
  },

  async create(payload) {
    if (USE_MOCK) {
      await delay(300);
      const apps = loadMockApps();
      const nextId = apps.length ? Math.max(...apps.map((a) => a.id)) + 1 : 1;
      const slug = payload.name
        .toLowerCase()
        .normalize('NFD')
        .replace(/[\u0300-\u036f]/g, '')
        .replace(/[^a-z0-9]+/g, '-')
        .replace(/(^-|-$)/g, '');

      const newApp = {
        id: nextId,
        name: payload.name,
        slug,
        repoOwner: payload.repoOwner,
        repoName: payload.repoName,
        branch: payload.branch || 'main',
        workflowFile: payload.workflowFile || 'deploy.yml',
        internalPort: Number(payload.internalPort) || 3000,
        externalPort: 4000 + nextId,
        status: 'Não publicado',
        currentStep: 0,
        lastDeployTag: null,
        lastDeployAt: null,
        envVariables: (payload.envVariables || []).map((v, i) => ({
          id: Date.now() + i,
          key: v.key.toUpperCase(),
        })),
        deployments: [],
      };
      apps.unshift(newApp);
      saveMockApps(apps);
      return newApp;
    }
    const { envVariables = [], ...appPayload } = payload;
    const { data } = await api.post('/applications', appPayload);
    for (const env of envVariables) {
      if (env.key && env.value) {
        await api.post(`/applications/${data.id}/env`, { key: env.key, value: env.value });
      }
    }
    return this.getById(data.id);
  },

  async update(id, payload) {
    if (USE_MOCK) {
      await delay(200);
      const apps = loadMockApps().map((a) =>
        a.id === Number(id) ? { ...a, ...payload } : a
      );
      saveMockApps(apps);
      return apps.find((a) => a.id === Number(id));
    }
    await api.put(`/applications/${id}`, payload);
    return this.getById(id);
  },

  async remove(id) {
    if (USE_MOCK) {
      await delay(200);
      saveMockApps(loadMockApps().filter((a) => a.id !== Number(id)));
      return;
    }
    await api.delete(`/applications/${id}`);
  },

  async triggerDeploy(id) {
    if (USE_MOCK) {
      await delay(250);
      const apps = loadMockApps();
      const idx = apps.findIndex((a) => a.id === Number(id));
      if (idx === -1) throw new Error('Projeto não encontrado');

      const deployNum = (apps[idx].deployments[0]?.id || 0) + 1;
      const imageTag = `deploy-${deployNum}`;
      const now = formatDate(new Date());

      apps[idx].status = 'Em fila';
      apps[idx].currentStep = 1;
      apps[idx].lastDeployTag = imageTag;
      apps[idx].lastDeployAt = now;
      apps[idx].deployments.unshift({
        id: deployNum,
        imageTag,
        status: 'Em andamento',
        isRollback: false,
        triggeredBy: 'Carlos Eduardo',
        startedAt: now,
        finishedAt: null,
      });
      saveMockApps(apps);

      // Simula progressão das etapas (Polling visual)
      const stages = [
        { delay: 2500, status: 'Buildando', step: 2 },
        { delay: 5500, status: 'Buildando', step: 3 },
        { delay: 8500, status: 'Publicando', step: 4 },
        { delay: 11500, status: 'Online', step: 5 },
      ];

      stages.forEach(({ delay: ms, status, step }) => {
        setTimeout(() => {
          const current = loadMockApps();
          const target = current.find((a) => a.id === Number(id));
          if (!target) return;
          target.status = status;
          target.currentStep = step;
          if (status === 'Online' && target.deployments[0]) {
            target.deployments.forEach((d, i) => {
              if (i > 0 && d.status === 'Online') d.status = 'Concluído';
            });
            target.deployments[0].status = 'Online';
            target.deployments[0].finishedAt = formatDate(new Date());
          }
          saveMockApps(current);
        }, ms);
      });

      return apps[idx];
    }
    await api.post(`/applications/${id}/deploy`);
    return this.getById(id);
  },

  async stop(id) {
    if (USE_MOCK) {
      await delay(250);
      const apps = loadMockApps();
      const app = apps.find((a) => a.id === Number(id));
      if (!app) throw new Error('Projeto não encontrado');
      if (app.status !== 'Online') {
        throw new Error('A aplicação precisa estar online para ser parada.');
      }
      app.status = 'Parada';
      app.currentStep = 0;
      app.deployments = app.deployments.map((d) =>
        d.status === 'Online' ? { ...d, status: 'Concluído' } : d
      );
      saveMockApps(apps);
      return app;
    }
    const { data } = await api.post(`/applications/${id}/stop`);
    return normalizeApp(data);
  },

  async addEnv(appId, key, value) {
    if (USE_MOCK) {
      await delay(150);
      const apps = loadMockApps();
      const app = apps.find((a) => a.id === Number(appId));
      app.envVariables.push({ id: Date.now(), key: key.toUpperCase() });
      saveMockApps(apps);
      return app.envVariables;
    }
    await api.post(`/applications/${appId}/env`, { key, value });
    const { data } = await api.get(`/applications/${appId}/env`);
    return data;
  },

  async updateEnv(appId, envId, value) {
    if (USE_MOCK) {
      await delay(150);
      return;
    }
    await api.put(`/applications/${appId}/env/${envId}`, { value });
  },

  async removeEnv(appId, envId) {
    if (USE_MOCK) {
      await delay(150);
      const apps = loadMockApps();
      const app = apps.find((a) => a.id === Number(appId));
      app.envVariables = app.envVariables.filter((v) => v.id !== envId);
      saveMockApps(apps);
      return;
    }
    await api.delete(`/applications/${appId}/env/${envId}`);
  },

  async rollback(appId, deployId) {
    if (USE_MOCK) {
      await delay(400);
      const apps = loadMockApps();
      const app = apps.find((a) => a.id === Number(appId));
      const targetDeploy = app.deployments.find((d) => d.id === deployId);
      const nextId = (app.deployments[0]?.id || 0) + 1;
      const now = formatDate(new Date());

      app.deployments.forEach((d) => {
        if (d.status === 'Online') d.status = 'Concluído';
      });
      app.deployments.unshift({
        id: nextId,
        imageTag: targetDeploy.imageTag,
        status: 'Online',
        isRollback: true,
        triggeredBy: 'Carlos Eduardo',
        startedAt: now,
        finishedAt: now,
      });
      app.status = 'Online';
      app.currentStep = 5;
      app.lastDeployTag = targetDeploy.imageTag;
      app.lastDeployAt = now;
      saveMockApps(apps);
      return app;
    }
    await api.post(`/deployments/${deployId}/rollback`);
    return this.getById(appId);
  },

  async restore(appId, deployId) {
    if (USE_MOCK) {
      const app = loadMockApps().find((a) => a.id === Number(appId));
      const target = app?.deployments.find((d) => d.id === deployId);
      if (!target || !['Online', 'Concluído'].includes(target.status) || !target.imageTag?.trim()) {
        throw new Error('Versão indisponível para restauração.');
      }
      if (app.deployments.some((d) => d.status === 'Em andamento')) {
        throw new Error('Já existe um deploy em andamento.');
      }
      // The original mock rollback already restores the selected image.
      return this.rollback(appId, deployId);
    }
    await api.post(`/deployments/${deployId}/restore`);
    return this.getById(appId);
  },

  async getLogs(appId, lines = 100) {
    if (USE_MOCK) {
      await delay(200);
      const app = loadMockApps().find((a) => a.id === Number(appId));
      if (!app) throw new Error('Projeto não encontrado.');
      if (['Não publicado', 'Parada', 'Erro'].includes(app.status)) return '';
      return [
        `[${new Date().toISOString()}] [INFO] Container ${app.slug} (${app.lastDeployTag}) iniciado na VPS FullFast`,
        `[${new Date().toISOString()}] [INFO] Carregando variáveis de /opt/fullfast/apps/${app.slug}/.env (chmod 600)`,
        `[${new Date().toISOString()}] [INFO] Escutando na porta interna ${app.internalPort} -> mapeada em localhost:${app.externalPort}`,
        `[${new Date().toISOString()}] [INFO] Healthcheck OK (200) - Exibindo últimas ${lines} linhas`,
      ].join('\n');
    }
    const { data } = await api.get(`/applications/${appId}/logs`, {
      params: { lines },
      timeout: 20000,
    });
    if (typeof data?.logs !== 'string') throw new Error('Resposta de logs inválida.');
    return data.logs;
  },
};
const mockGithubRepos = [
  {
    id: 1001,
    name: 'projeto-integrador-fap-2026',
    fullName: 'ViniciusS4ntos/projeto-integrador-fap-2026',
    description: 'Projeto Integrador FAP DevOps',
    htmlUrl: 'https://github.com/ViniciusS4ntos/projeto-integrador-fap-2026',
    cloneUrl: 'https://github.com/ViniciusS4ntos/projeto-integrador-fap-2026.git',
    defaultBranch: 'main',
    privateRepo: false,
    language: 'JavaScript',
  },
  {
    id: 1002,
    name: 'iplook',
    fullName: 'ViniciusS4ntos/iplook',
    description: 'Consulta de IP e rede',
    htmlUrl: 'https://github.com/ViniciusS4ntos/iplook',
    cloneUrl: 'https://github.com/ViniciusS4ntos/iplook.git',
    defaultBranch: 'main',
    privateRepo: false,
    language: 'Python',
  },
  {
    id: 1003,
    name: 'helper-network-linux',
    fullName: 'ViniciusS4ntos/helper-network-linux',
    description: 'Utilitários de rede para Linux',
    htmlUrl: 'https://github.com/ViniciusS4ntos/helper-network-linux',
    cloneUrl: 'https://github.com/ViniciusS4ntos/helper-network-linux.git',
    defaultBranch: 'main',
    privateRepo: true,
    language: 'Shell',
  },
];

export const githubService = {
  async listRepos() {
    if (USE_MOCK) {
      await delay(250);
      return mockGithubRepos;
    }
    const { data } = await api.get('/github/repos');
    return Array.isArray(data) ? data : [];
  },

  async importRepo({ fullName, appName, branch }) {
    if (USE_MOCK) {
      await delay(300);
      const [repoOwner = '', repoName = ''] = String(fullName || '').split('/');
      const apps = loadMockApps();
      const exists = apps.some(
        (a) => `${a.repoOwner}/${a.repoName}`.toLowerCase() === String(fullName).toLowerCase()
      );
      if (exists) {
        const err = new Error('Esse repositório já foi importado.');
        err.response = { status: 409, data: { message: 'Repositório já importado.' } };
        throw err;
      }
      return applicationService.create({
        name: appName || repoName,
        repoOwner,
        repoName,
        branch: branch || 'main',
        workflowFile: 'deploy.yml',
        internalPort: 3000,
      });
    }

    const { data } = await api.post('/github/repos/import', {
      fullName,
      appName: appName || undefined,
      branch: branch || undefined,
    });
    return data;
  },
};

export default api;
