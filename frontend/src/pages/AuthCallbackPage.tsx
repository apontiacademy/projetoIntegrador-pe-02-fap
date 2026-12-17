import { useEffect } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { useAuth } from '../auth/useAuth'

// Rota para onde o back-end redireciona depois do login com GitHub:
// /auth/callback?token=<JWT>
export default function AuthCallbackPage() {
  const [params] = useSearchParams()
  const { loginWithToken } = useAuth()
  const navigate = useNavigate()
  const token = params.get('token')

  useEffect(() => {
    if (!token) {
      navigate('/login?error=github', { replace: true })
      return
    }
    let cancelled = false
    loginWithToken(token)
      .then(() => {
        // replace: tira o token da URL e do histórico do navegador
        if (!cancelled) navigate('/projetos', { replace: true })
      })
      .catch(() => {
        if (!cancelled) navigate('/login?error=github', { replace: true })
      })
    return () => {
      cancelled = true
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [token])

  return (
    <div className="flex min-h-screen items-center justify-center bg-slate-50 text-sm text-slate-500">
      Entrando com GitHub...
    </div>
  )
}