import { useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import { api } from '../api'
import type { AuthResult, User } from '../types'
import { AuthContext } from './authContext'
import { AUTH_EXPIRED_EVENT, clearSession, getStoredUser, saveSession } from './session'

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(() => getStoredUser())

  // Se a API recusar o token, encerra a sessão e o ProtectedRoute leva ao login.
  useEffect(() => {
    function handleExpired() {
      clearSession()
      setUser(null)
    }
    window.addEventListener(AUTH_EXPIRED_EVENT, handleExpired)
    return () => window.removeEventListener(AUTH_EXPIRED_EVENT, handleExpired)
  }, [])

  function startSession(result: AuthResult) {
    const { token, ...profile } = result
    saveSession(token, profile)
    setUser(profile)
  }

  // Login com GitHub: o back devolve só o JWT, então buscamos o perfil em /auth/me.
  async function loginWithToken(token: string) {
    const me = await api.me(token)
    const profile: User = { id: me.id, name: me.name, email: me.email, role: me.role }
    saveSession(token, profile)
    setUser(profile)
  }
  
  async function login(email: string, password: string) {
    startSession(await api.login(email, password))
  }

  async function register(name: string, email: string, password: string) {
    startSession(await api.register(name, email, password))
  }

  function logout() {
    clearSession()
    setUser(null)
  }

  return (
    <AuthContext.Provider value={{ user, login, register, loginWithToken, logout }}>
      {children}
    </AuthContext.Provider>
  )
}