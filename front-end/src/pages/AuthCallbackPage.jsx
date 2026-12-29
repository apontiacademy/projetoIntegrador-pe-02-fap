import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useAuth } from '../contexts/useAuth';

export default function AuthCallbackPage() {
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const { completeGithubLogin } = useAuth();
  const [asyncError, setAsyncError] = useState('');
  const processedRef = useRef(false);

  const oauthError = searchParams.get('error');
  const code = searchParams.get('code');
  const state = searchParams.get('state');

  const paramError = oauthError
    ? 'Autenticação cancelada ou negada pelo GitHub.'
    : !code
      ? 'Código de autorização do GitHub ausente na URL.'
      : '';

  useEffect(() => {
    if (paramError || processedRef.current) return;
    processedRef.current = true;

    completeGithubLogin(code, state)
      .then(() => navigate('/', { replace: true }))
      .catch((err) => {
        setAsyncError(
          err.response?.data?.message ||
            err.message ||
            'Não foi possível concluir o login com o GitHub.'
        );
      });
  }, [code, completeGithubLogin, navigate, paramError, state]);

  const error = paramError || asyncError;

  return (
    <div className="flex min-h-screen items-center justify-center bg-[#FAFAFA] px-4 text-gray-900">
      <div className="w-full max-w-md rounded-3xl border border-gray-200 bg-white p-8 text-center shadow-sm">
        {error ? (
          <>
            <h1 className="text-lg font-bold text-gray-900">Falha na autenticação</h1>
            <p className="mt-2 text-sm text-red-600">{error}</p>
            <Link
              to="/login"
              className="mt-6 inline-flex items-center justify-center rounded-full bg-gray-900 px-5 py-2.5 text-sm font-semibold text-white transition hover:bg-gray-800"
            >
              Voltar para o login
            </Link>
          </>
        ) : (
          <>
            <h1 className="text-lg font-bold text-gray-900">Conectando com o GitHub...</h1>
            <p className="mt-2 text-sm text-gray-500">
              Validando sua conta com o servidor da plataforma.
            </p>
          </>
        )}
      </div>
    </div>
  );
}
