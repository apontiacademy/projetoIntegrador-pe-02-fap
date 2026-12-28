import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import api from '../services/api';

const AuthContext = createContext(null);

const USE_MOCK = import.meta.env.VITE_USE_MOCK === 'true';
const GITHUB_CLIENT_ID = import.meta.env.VITE_GITHUB_CLIENT_ID || '';
const GITHUB_REDIRECT_URI =
  import.meta.env.VITE_GITHUB_REDIRECT_URI || `${window.location.origin}/auth/callback`;

const TOKEN_KEY = 'terabits_token';
const USER_KEY = 'terabits_user';
const OAUTH_STATE_KEY = 'terabits_oauth_state';

function normalizeUser(raw) {
  if (!raw) return null;
  return {
    id: raw.id,
    githubLogin: raw.githubLogin || raw.login || '',
    name: raw.name || raw.githubLogin || raw.email || 'GitHub User',
    email: raw.email || '',
  };
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;

    async function restoreSession() {
      const token = localStorage.getItem(TOKEN_KEY);
      const savedUser = localStorage.getItem(USER_KEY);

      if (USE_MOCK) {
        if (savedUser) {
          try {
            if (active) setUser(normalizeUser(JSON.parse(savedUser)));
          } catch {
            localStorage.removeItem(USER_KEY);
          }
        }
        if (active) setLoading(false);
        return;
      }

      if (!token) {
        if (active) setLoading(false);
        return;
      }

      try {
        const { data } = await api.get('/auth/me');
        const normalized = normalizeUser(data);
        localStorage.setItem(USER_KEY, JSON.stringify(normalized));
        if (active) setUser(normalized);
      } catch {
        localStorage.removeItem(TOKEN_KEY);
        localStorage.removeItem(USER_KEY);
        if (active) setUser(null);
      } finally {
        if (active) setLoading(false);
      }
    }

    restoreSession();
    return () => {
      active = false;
    };
  }, []);

  const loginWithGithub = useCallback(async () => {
    if (USE_MOCK) {
      const mockUser = {
        id: 1,
        githubLogin: 'carlos-fullfast',
        name: 'Carlos Eduardo',
        email: 'carlos@fullfast.com.br',
      };
      localStorage.setItem(TOKEN_KEY, 'mock-jwt-token');
      localStorage.setItem(USER_KEY, JSON.stringify(mockUser));
      setUser(mockUser);
      return { redirected: false, user: mockUser };
    }

    if (!GITHUB_CLIENT_ID) {
      throw new Error(
        'VITE_GITHUB_CLIENT_ID não configurado. Crie um OAuth App no GitHub e adicione no .env.'
      );
    }

    const state =
      typeof crypto !== 'undefined' && crypto.randomUUID
        ? crypto.randomUUID()
        : String(Date.now());
    sessionStorage.setItem(OAUTH_STATE_KEY, state);

    const params = new URLSearchParams({
      client_id: GITHUB_CLIENT_ID,
      redirect_uri: GITHUB_REDIRECT_URI,
      scope: 'read:user user:email repo workflow',
      state,
    });

    window.location.assign(`https://github.com/login/oauth/authorize?${params.toString()}`);
    return { redirected: true };
  }, []);

  const completeGithubLogin = useCallback(async (code, returnedState) => {
    const expectedState = sessionStorage.getItem(OAUTH_STATE_KEY);
    sessionStorage.removeItem(OAUTH_STATE_KEY);

    if (expectedState && returnedState && expectedState !== returnedState) {
      throw new Error('Falha na validação de segurança (state OAuth inválido).');
    }

    const { data } = await api.post('/auth/github', { code });
    const normalized = normalizeUser(data.user);

    localStorage.setItem(TOKEN_KEY, data.token);
    localStorage.setItem(USER_KEY, JSON.stringify(normalized));
    setUser(normalized);

    return normalized;
  }, []);

  const logout = useCallback(() => {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
    sessionStorage.removeItem(OAUTH_STATE_KEY);
    setUser(null);
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        loading,
        isAuthenticated: !!user,
        loginWithGithub,
        completeGithubLogin,
        logout,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export const useAuth = () => useContext(AuthContext);
