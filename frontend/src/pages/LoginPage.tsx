import { useState } from 'react'
import type { FormEvent } from 'react'
import { Navigate, useNavigate, useSearchParams } from 'react-router-dom'
import { ApiError, GITHUB_LOGIN_URL } from '../api/http'
import { useAuth } from '../auth/useAuth'
import { btnOutline, btnPrimary, cardClass, inputClass, labelClass } from '../components/ui'
import { errorMessage } from '../utils'

export default function LoginPage() {
  const { user, login, register } = useAuth()
  const navigate = useNavigate()
  const [mode, setMode] = useState<'login' | 'register'>('login')
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)
  const [searchParams] = useSearchParams()
  const githubFailed = searchParams.get('error') === 'github'

  if (user) return <Navigate to="/projetos" replace />

  const isLogin = mode === 'login'

  async function handleSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    setError(null)
    setLoading(true)
    try {
      if (isLogin) await login(email, password)
      else await register(name, email, password)
      navigate('/projetos')
    } catch (err) {
      if (isLogin && err instanceof ApiError && err.status === 401) {
        setError('E-mail ou senha inválidos.')
      } else {
        setError(errorMessage(err))
      }
    } finally {
      setLoading(false)
    }
  }

  function toggleMode() {
    setMode(isLogin ? 'register' : 'login')
    setError(null)
  }

  return (
    <div className="flex min-h-screen items-center justify-center bg-slate-50 px-4">
      <form onSubmit={handleSubmit} className={`${cardClass} w-full max-w-sm p-6 shadow-sm`}>
        <div className="mb-5 flex items-center gap-2.5">
          <span className="grid h-9 w-9 place-items-center rounded-[10px] bg-[linear-gradient(135deg,#ff6a3d,#ffb23d)]">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="#14100a" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
              <path d="M12 19V6M6 11l6-6 6 6" />
            </svg>
          </span>
          <div>
            <h1 className="text-xl font-extrabold leading-tight">Terabits Deploy</h1>
            <p className="text-xs text-slate-500">Acesse o painel da equipe</p>
          </div>
        </div>

        {!isLogin && (
          <>
            <label className={labelClass} htmlFor="name">Nome</label>
            <input
              id="name"
              className={`${inputClass} mb-3`}
              placeholder="Seu nome"
              value={name}
              onChange={(e) => setName(e.target.value)}
              required
              minLength={2}
            />
          </>
        )}

        <label className={labelClass} htmlFor="email">E-mail</label>
        <input
          id="email"
          type="email"
          className={`${inputClass} mb-3`}
          placeholder="voce@terabits.com"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          required
        />

        <label className={labelClass} htmlFor="password">Senha</label>
        <input
          id="password"
          type="password"
          className={`${inputClass} mb-3`}
          placeholder="Senha"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          required
          minLength={isLogin ? undefined : 6}
        />

        {(error || githubFailed) && (
          <p className="mb-3 text-xs text-red-600">
            {error ?? 'Não foi possível entrar com o GitHub. Tente novamente.'}
          </p>
        )}

        <button type="submit" className={`${btnPrimary} w-full`} disabled={loading}>
          {loading ? 'Aguarde...' : isLogin ? 'Entrar' : 'Criar conta'}
        </button>

        <div className="my-4 flex items-center gap-3 text-xs text-slate-500">
          <span className="h-px flex-1 bg-slate-200" />
          ou
          <span className="h-px flex-1 bg-slate-200" />
        </div>

        <a href={GITHUB_LOGIN_URL} className={`${btnOutline} w-full gap-2`}>
          <svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
            <path d="M12 .5C5.65.5.5 5.65.5 12c0 5.08 3.29 9.39 7.86 10.91.58.1.79-.25.79-.56v-2c-3.2.7-3.88-1.54-3.88-1.54-.52-1.33-1.28-1.69-1.28-1.69-1.04-.71.08-.7.08-.7 1.16.08 1.77 1.19 1.77 1.19 1.03 1.76 2.69 1.25 3.35.96.1-.74.4-1.25.73-1.54-2.55-.29-5.24-1.28-5.24-5.69 0-1.26.45-2.28 1.19-3.08-.12-.29-.52-1.46.11-3.04 0 0 .97-.31 3.17 1.18a11 11 0 0 1 5.77 0c2.2-1.49 3.17-1.18 3.17-1.18.63 1.58.23 2.75.11 3.04.74.8 1.19 1.82 1.19 3.08 0 4.42-2.69 5.39-5.25 5.68.41.35.78 1.05.78 2.12v3.14c0 .31.21.67.8.56A11.5 11.5 0 0 0 23.5 12C23.5 5.65 18.35.5 12 .5Z" />
          </svg>
          Entrar com GitHub
        </a>

        <button
          type="button"
          className="mt-4 w-full text-center text-xs text-blue-700 hover:underline"
          onClick={toggleMode}
        >
          {isLogin ? 'Ainda não tem conta? Criar conta' : 'Já tem conta? Entrar'}
        </button>
      </form>
    </div>
  )
}