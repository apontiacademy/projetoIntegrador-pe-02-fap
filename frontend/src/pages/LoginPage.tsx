import { useState } from 'react'
import type { FormEvent } from 'react'
import { Navigate, useNavigate } from 'react-router-dom'
import { ApiError } from '../api/http'
import { useAuth } from '../auth/useAuth'
import { btnPrimary, cardClass, inputClass, labelClass } from '../components/ui'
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

        {error && <p className="mb-3 text-xs text-red-600">{error}</p>}

        <button type="submit" className={`${btnPrimary} w-full`} disabled={loading}>
          {loading ? 'Aguarde...' : isLogin ? 'Entrar' : 'Criar conta'}
        </button>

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