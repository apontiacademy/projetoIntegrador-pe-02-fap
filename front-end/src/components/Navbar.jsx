import { Link, useLocation, useNavigate } from 'react-router-dom';
import { CircleHelp, LogOut, Plus, Server } from 'lucide-react';
import { useAuth } from '../contexts/AuthContext';
import { startDashboardTour } from '../utils/productTour';
import ThemeToggle from './ThemeToggle';

export default function Navbar() {
  const { user, logout } = useAuth();
  const location = useLocation();
  const navigate = useNavigate();

  const handleLogout = () => {
    logout();
    navigate('/login');
  };

  const handleStartTour = () => {
    if (location.pathname === '/') {
      startDashboardTour({ force: true });
    } else {
      navigate('/?tour=1');
    }
  };

  return (
    <header className="sticky top-4 z-40 mx-auto max-w-6xl px-4">
      <div className="flex items-center justify-between rounded-full border border-gray-200/80 bg-white/95 px-5 py-3 shadow-sm backdrop-blur">
        {/* Logotipo FullFast */}
        <Link to="/" className="flex items-center gap-2.5">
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
          <span className="hidden rounded-full bg-blue-50 px-2.5 py-0.5 text-[11px] font-semibold text-blue-600 sm:inline-block">
            DEPLOY CLOUD
          </span>
        </Link>

        {/* Navegação central */}
        <nav className="hidden items-center gap-6 text-sm font-medium text-gray-600 md:flex">
          <Link
            to="/"
            className={`transition hover:text-gray-900 ${
              location.pathname === '/' ? 'font-semibold text-gray-900' : ''
            }`}
          >
            Projetos
          </Link>
          <Link
            to="/projects/new"
            className={`transition hover:text-gray-900 ${
              location.pathname === '/projects/new' ? 'font-semibold text-gray-900' : ''
            }`}
          >
            Novo Deploy
          </Link>
          <span
            data-tour="vps-status"
            className="inline-flex items-center gap-1.5 text-xs text-gray-400"
          >
            <Server className="h-3.5 w-3.5 text-emerald-500" />
            VPS Local: 4000–4020
          </span>
        </nav>

        {/* Ações direita */}
        <div className="flex items-center gap-3">
          <span className="hidden text-xs font-medium text-gray-500 sm:inline">
            {user?.name}
          </span>
          <Link
            to="/projects/new"
            data-tour="new-project-btn"
            className="inline-flex items-center gap-1.5 rounded-full bg-gray-900 px-4 py-2 text-xs font-semibold text-white transition hover:bg-gray-800"
          >
            <Plus className="h-3.5 w-3.5" />
            Novo Projeto
          </Link>
          <ThemeToggle />
          <button
            type="button"
            onClick={handleStartTour}
            data-tour="tour-replay-btn"
            title="Tour guiado da plataforma"
            aria-label="Iniciar tour guiado"
            className="rounded-full border border-gray-200 p-2 text-gray-500 transition hover:bg-gray-100 hover:text-gray-900"
          >
            <CircleHelp className="h-4 w-4" />
          </button>
          <button
            onClick={handleLogout}
            title="Sair"
            className="rounded-full border border-gray-200 p-2 text-gray-500 transition hover:bg-gray-100 hover:text-gray-900"
          >
            <LogOut className="h-4 w-4" />
          </button>
        </div>
      </div>
    </header>
  );
}