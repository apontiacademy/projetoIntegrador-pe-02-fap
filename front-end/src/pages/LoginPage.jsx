import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowUpRight, Server, ShieldCheck } from 'lucide-react';
import { useAuth } from '../contexts/AuthContext';
import ThemeToggle from '../components/ThemeToggle';

export default function LoginPage() {
  const { loginWithGithub } = useAuth();
  const navigate = useNavigate();
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    setLoading(true);
    try {
      const result = await loginWithGithub();
      if (!result?.redirected) {
        navigate('/');
      }
    } catch (err) {
      setError(err.response?.data?.message || err.message || 'Credenciais inválidas.');
      setLoading(false);
    }
  };

  return (
    <div className="min-h-screen bg-[#FAFAFA] text-gray-900">
      <header className="mx-auto max-w-6xl px-4 pt-6">
        <div className="flex items-center justify-between rounded-full border border-gray-200/80 bg-white px-6 py-3 shadow-sm">
          <div className="flex items-center gap-2.5">
            <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-gray-900 text-sm font-extrabold text-white">
              F
            </span>
            <div className="leading-tight">
              <span className="block text-sm font-extrabold tracking-wider text-gray-900">
                FULLFAST
              </span>
              <span className="block text-[10px] font-semibold tracking-wide text-gray-400">
                by TeraFast
              </span>
            </div>
          </div>

          <div className="hidden items-center gap-6 text-xs font-medium text-gray-500 md:flex">
            <span>Automação DevOps</span>
            <span>GitHub Actions + GHCR</span>
            <span>VPS Simulada</span>
          </div>

          <ThemeToggle />
        </div>
      </header>

      <main className="mx-auto grid max-w-6xl items-center gap-12 px-4 py-14 lg:grid-cols-12 lg:py-20">
        <div className="space-y-6 lg:col-span-7">
          <div className="inline-flex items-center gap-2 rounded-full border border-gray-200 bg-white px-3.5 py-1.5 text-[11px] font-semibold tracking-widest text-gray-600 uppercase shadow-2xs">
            <span className="h-2 w-2 rounded-full bg-blue-600" />
            SOLUÇÕES EM TECNOLOGIA & DEVOPS
          </div>

          <h1 className="text-4xl leading-tight font-extrabold tracking-tight text-gray-900 sm:text-5xl lg:text-6xl">
            Do código ao ar{' '}
            <span className="text-blue-600">em minutos</span> sem tocar no terminal.
          </h1>

          <p className="max-w-xl text-base leading-relaxed text-gray-500 sm:text-lg">
            Plataforma desenvolvida pela equipe <strong className="font-semibold text-gray-800">TeraFast</strong> para
            automação de builds via GitHub Actions, gestão de segredos criptografados e publicação
            imediata em containers Docker.
          </p>

          <div className="flex flex-wrap gap-3 pt-2">
            <span className="inline-flex items-center gap-2 rounded-full border border-gray-200 bg-white px-4 py-2 text-xs font-medium text-gray-700">
              <ShieldCheck className="h-4 w-4 text-blue-600" />
              Segredos AES-256-GCM
            </span>
            <span className="inline-flex items-center gap-2 rounded-full border border-gray-200 bg-white px-4 py-2 text-xs font-medium text-gray-700">
              <Server className="h-4 w-4 text-blue-600" />
              Deploy & Rollback em 1 clique
            </span>
          </div>
        </div>

        <div id="login-card" className="lg:col-span-5">
          <div className="rounded-3xl border border-gray-200/90 bg-white p-8 shadow-sm">
            <div className="mb-6">
              <h2 className="text-xl font-bold text-gray-900">Entrar na Plataforma</h2>
              <p className="mt-1 text-sm text-gray-500">
                Entre com sua conta GitHub para acessar a demonstração.
              </p>
            </div>

            {error && (
              <div className="mb-4 rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-xs font-medium text-red-700">
                {error}
              </div>
            )}

            <form onSubmit={handleSubmit} className="space-y-4">
  <button
    type="submit"
    disabled={loading}
    className="flex w-full items-center justify-center gap-3 rounded-full bg-gray-900 py-3 text-sm font-semibold text-white transition hover:bg-gray-800 disabled:opacity-60"
  >
    {loading ? 'Autenticando...' : 'Entrar com GitHub'}
    <ArrowUpRight className="h-4 w-4" />
  </button>
  <p className="text-center text-xs text-gray-500">
    Autenticação via GitHub OAuth
  </p>
  <p className="text-center text-xs text-gray-500">
    Ambiente de demonstração - dados simulados
  </p>
</form>
          </div>
        </div>
      </main>

      <footer className="mx-auto max-w-6xl px-4 pb-8 text-center text-xs text-gray-400">
        FullFast · Desenvolvido pela equipe <span className="font-semibold text-gray-600">TeraFast</span>
      </footer>
    </div>
  );
}
