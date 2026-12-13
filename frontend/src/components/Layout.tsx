import { Link, NavLink, Outlet, useNavigate } from 'react-router-dom'
import { useAuth } from '../auth/useAuth'
import { btnOutline } from './ui'

export default function Layout() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()

  function handleLogout() {
    logout()
    navigate('/login')
  }

  return (
    <div className="min-h-screen text-slate-900">
      <header className="border-b border-slate-200 bg-slate-50 backdrop-blur-md">
        <div className="mx-auto flex h-14 max-w-6xl items-center justify-between px-4">
          <div className="flex items-center gap-6">
            <Link to="/projetos" className="flex items-center gap-2.5 text-base font-extrabold tracking-tight">
              <span className="grid h-8 w-8 place-items-center rounded-[10px] bg-[linear-gradient(135deg,#ff6a3d,#ffb23d)]">
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="#14100a" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                  <path d="M12 19V6M6 11l6-6 6 6" />
                </svg>
              </span>
              Terabits Deploy
            </Link>
            <NavLink
              to="/projetos"
              className={({ isActive }) =>
                `text-sm font-semibold ${isActive ? 'text-blue-600' : 'text-slate-600 hover:text-slate-900'}`
              }
            >
              Projetos
            </NavLink>
          </div>
          <div className="flex items-center gap-3 text-sm text-slate-600">
            <span className="hidden sm:inline">{user?.name}</span>
            <button className={btnOutline} onClick={handleLogout}>
              Sair
            </button>
          </div>
        </div>
      </header>
      <main className="mx-auto max-w-6xl px-4 py-8">
        <Outlet />
      </main>
    </div>
  )
}