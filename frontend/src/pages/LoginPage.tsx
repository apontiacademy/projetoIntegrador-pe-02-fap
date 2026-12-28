import { useState } from 'react'
import type { FormEvent } from 'react'
import { Navigate, useNavigate, useSearchParams } from 'react-router-dom'
import { ApiError, GITHUB_LOGIN_URL } from '../api/http'
import { useAuth } from '../auth/useAuth'
import PipelineAnimation from '../components/PipelineAnimation'
import { btnOutline, btnPrimary, inputClass, labelClass } from '../components/ui'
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
    <div className="mx-auto grid min-h-screen max-w-[1180px] items-center gap-10 px-5 py-8 lg:grid-cols-[1.15fr_0.85fr] lg:gap-14 lg:px-10 lg:py-12">
      <section>
        <div className="mb-8 flex items-center gap-2.5 text-lg font-extrabold lg:mb-11">
          <span className="grid h-9 w-9 place-items-center rounded-[11px] bg-[linear-gradient(135deg,#ff6a3d,#ffb23d)]">
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="#14100a" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
              <path d="M12 19V6M6 11l6-6 6 6" />
            </svg>
          </span>
          Terabits Deploy
        </div>

        <h1 className="text-[clamp(34px,4.6vw,56px)] font-extrabold leading-[1.08] tracking-[-0.025em]">
          Deploy na{' '}
          <span className="bg-[linear-gradient(135deg,#ff6a3d,#ffb23d)] bg-clip-text text-transparent">
            velocidade
          </span>{' '}
          da sua ideia.
        </h1>
        <p className="mt-4 max-w-md text-[17px] leading-relaxed text-slate-600">
          Pipeline, rollback e logs em um só lugar.
        </p>

        <PipelineAnimation />
      </section>

      <form onSubmit={handleSubmit} className="login-card w-full max-w-[430px] justify-self-center p-7 sm:p-9">
        <h2 className="text-[26px] font-extrabold tracking-tight">{isLogin ? 'Entrar' : 'Criar conta'}</h2>
        <p className="mb-6 mt-1.5 text-slate-600">Acesse o painel da equipe.</p>

        {!isLogin && (
          <>
            <label className={labelClass} htmlFor="name">Nome</label>
            <input
              id="name"
              className={`${inputClass} mb-3 !py-2.5`}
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
          className={`${inputClass} mb-3 !py-2.5`}
          placeholder="voce@terabits.com"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          required
        />

        <label className={labelClass} htmlFor="password">Senha</label>
        <input
          id="password"
          type="password"
          className={`${inputClass} mb-3 !py-2.5`}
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

        <button type="submit" className={`${btnPrimary} w-full !py-3`} disabled={loading}>
          {loading ? 'Aguarde...' : isLogin ? 'Entrar' : 'Criar conta'}
        </button>

        <div className="my-4 flex items-center gap-3 text-xs text-slate-500">
          <span className="h-px flex-1 bg-slate-200" />
          ou
          <span className="h-px flex-1 bg-slate-200" />
        </div>

        <a href={GITHUB_LOGIN_URL} className={`${btnOutline} w-full gap-2 !py-3`}>
          <svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
            <path d="M12 .5C5.65.5.5 5.65.5 12c0 5.08 3.29 9.39 7.86 10.91.58.1.79-.25.79-.56v-2c-3.2.7-3.88-1.54-3.88-1.54-.52-1.33-1.28-1.69-1.28-1.69-1.04-.71.08-.7.08-.7 1.16.08 1.77 1.19 1.77 1.19 1.03 1.76 2.69 1.25 3.35.96.1-.74.4-1.25.73-1.54-2.55-.29-5.24-1.28-5.24-5.69 0-1.26.45-2.28 1.19-3.08-.12-.29-.52-1.46.11-3.04 0 0 .97-.31 3.17 1.18a11 11 0 0 1 5.77 0c2.2-1.49 3.17-1.18 3.17-1.18.63 1.58.23 2.75.11 3.04.74.8 1.19 1.82 1.19 3.08 0 4.42-2.69 5.39-5.25 5.68.41.35.78 1.05.78 2.12v3.14c0 .31.21.67.8.56A11.5 11.5 0 0 0 23.5 12C23.5 5.65 18.35.5 12 .5Z" />
          </svg>
          Entrar com GitHub
        </a>

        <button
          type="button"
          className="mt-4 w-full py-2 text-center text-xs text-blue-600 hover:underline"
          onClick={toggleMode}
        >
          {isLogin ? 'Ainda não tem conta? Criar conta' : 'Já tem conta? Entrar'}
        </button>
      </form>
    </div>
  )
}