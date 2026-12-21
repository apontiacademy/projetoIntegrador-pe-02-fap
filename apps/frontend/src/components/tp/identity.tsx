import { Eye, EyeOff, Github, Gitlab } from "lucide-react";
import { useEffect, useState } from "react";
import { AuthScreen, Btn, Card, Title } from "./ui";
import { ApiError } from "@/api/http-client";
import {
  message,
  oauth,
  oauthProviders,
  primary,
  secondary,
  useResource,
  useTask,
  write,
  type OAuthProvider,
} from "@/api/live";

export function PasswordInput({ id, newPassword = false }: { id: string; newPassword?: boolean }) {
  const [showPassword, setShowPassword] = useState(false);
  return (
    <div className="relative">
      <input
        required
        id={id}
        className="tp-field pr-12"
        type={showPassword ? "text" : "password"}
        name="password"
        autoComplete={newPassword ? "new-password" : "current-password"}
        minLength={newPassword ? 12 : undefined}
        maxLength={newPassword ? 128 : undefined}
      />
      <button
        type="button"
        className="absolute inset-y-0 right-0 grid w-11 place-items-center rounded-md text-muted-foreground hover:text-foreground focus-visible:outline-2 focus-visible:outline-ring"
        aria-label={showPassword ? "Ocultar senha" : "Mostrar senha"}
        onClick={() => setShowPassword(!showPassword)}
      >
        {showPassword ? <EyeOff size={18} /> : <Eye size={18} />}
      </button>
    </div>
  );
}
export function AccessLink({ reset = false }: { reset?: boolean }) {
  const [link, setLink] = useState({ token: "", version: 0 });
  useEffect(() => {
    function readLink() {
      if (!window.location.hash) return;
      const token = new URLSearchParams(window.location.hash.slice(1)).get("token") || "";
      setLink((previous) => ({ token, version: previous.version + 1 }));
      window.history.replaceState(
        history.state,
        "",
        window.location.pathname + window.location.search,
      );
    }
    readLink();
    window.addEventListener("hashchange", readLink);
    return () => window.removeEventListener("hashchange", readLink);
  }, []);
  return <AccessLinkForm key={link.version} initialToken={link.token} reset={reset} />;
}

function AccessLinkForm({ initialToken, reset }: { initialToken: string; reset: boolean }) {
  const [existing, setExisting] = useState(false);
  const [token, setToken] = useState(initialToken),
    [done, setDone] = useState(false);
  const { run, busy, error } = useTask();
  return (
    <AuthScreen
      heading={
        done
          ? reset
            ? "Senha alterada"
            : "Convite aceito"
          : reset
            ? "Redefinir senha"
            : "Aceitar convite"
      }
      desc={
        done
          ? existing
            ? "A equipe já está disponível no painel."
            : "Entre com seu e-mail e senha."
          : reset
            ? "Escolha uma nova senha para acessar o Teraploy."
            : "Use o e-mail que recebeu o convite."
      }
    >
      {done ? (
        <Btn to={existing ? "/projetos" : "/"} kind="primary" wide>
          {existing ? "Ver projetos" : "Entrar"}
        </Btn>
      ) : (
        <form
          className="space-y-4"
          onSubmit={(e) => {
            e.preventDefault();
            const data = new FormData(e.currentTarget);
            void run(async () => {
              try {
                await write(reset ? "auth/password-reset/confirm" : "auth/invitations/accept", {
                  token,
                  password: data.get("password"),
                });
              } catch (failure) {
                if (
                  !reset &&
                  failure instanceof ApiError &&
                  failure.code === "INVALID_CREDENTIALS"
                ) {
                  throw new ApiError(
                    failure.status,
                    failure.code,
                    existing
                      ? "Confira sua senha atual. Se o link foi revogado, expirou ou já foi usado, peça um novo convite ao administrador."
                      : "O link pode ter sido revogado, expirado ou já usado. Peça um novo convite ao administrador.",
                  );
                }
                throw failure;
              }
              setDone(true);
              setToken("");
            });
          }}
        >
          {!reset && (
            <label className="flex items-center gap-2 text-sm">
              <input
                type="checkbox"
                checked={existing}
                disabled={busy}
                onChange={(event) => setExisting(event.target.checked)}
              />
              Já tenho uma conta no Teraploy
            </label>
          )}
          {existing && (
            <p className="text-sm leading-6 text-muted-foreground">
              Se ainda não entrou,{" "}
              <a
                href="/"
                target="_blank"
                rel="noopener noreferrer"
                className="text-primary underline"
              >
                faça login em outra aba
              </a>{" "}
              com o e-mail do convite. Depois, volte aqui e confirme sua senha atual.
            </p>
          )}
          <div className="grid gap-2 text-sm">
            <label htmlFor="access-password">{existing ? "Senha atual" : "Nova senha"}</label>
            <PasswordInput key={String(existing)} id="access-password" newPassword={!existing} />
            {!existing && <p className="text-muted-foreground">Use de 12 a 128 caracteres.</p>}
          </div>
          {!token && <p role="alert">Abra o link completo enviado pelo administrador.</p>}
          {error && (
            <div role="alert" className="space-y-1 rounded-md border border-border p-3 text-sm">
              <p className="font-semibold">
                {reset ? "Não foi possível alterar a senha" : "Não foi possível aceitar o convite"}
              </p>
              <p className="break-words leading-relaxed">{error}</p>
            </div>
          )}
          <button disabled={busy || !token} className={primary + " w-full min-h-12"}>
            {busy ? "Salvando…" : reset ? "Alterar senha" : "Aceitar convite"}
          </button>
          {!reset && !existing && token && (
            <div className="grid gap-3 border-t border-border pt-4">
              <p className="text-sm text-muted-foreground">
                Para aceitar com GitHub ou GitLab, use uma conta com o e-mail do convite verificado.
              </p>
              <button
                type="button"
                disabled={busy}
                className={secondary + " gap-2"}
                onClick={() =>
                  run(() => oauth("github", { purpose: "invitation", invitationToken: token }))
                }
              >
                <Github size={18} aria-hidden /> Continuar com GitHub
              </button>
              <button
                type="button"
                disabled={busy}
                className={secondary + " gap-2"}
                onClick={() =>
                  run(() => oauth("gitlab", { purpose: "invitation", invitationToken: token }))
                }
              >
                <Gitlab size={18} className="text-orange-500" aria-hidden /> Continuar com GitLab
              </button>
            </div>
          )}
          {(reset || !token) && (
            <Btn to="/" kind="ghost" wide>
              Voltar ao login
            </Btn>
          )}
        </form>
      )}
    </AuthScreen>
  );
}
export function Recovery() {
  return (
    <AuthScreen
      heading="Recuperar acesso"
      desc="Peça ao administrador do Teraploy um link de redefinição de senha. Informe o e-mail da sua conta."
    >
      <p className="text-sm leading-6 text-muted-foreground">
        O link vale por 20 minutos após a emissão. Abra o link, escolha uma nova senha e volte ao
        login.
      </p>
      <p className="text-sm leading-6 text-muted-foreground">
        Sem acesso ao autenticador? Use um código de recuperação na etapa de verificação.
      </p>
      <Btn to="/" kind="primary" wide>
        Voltar ao login
      </Btn>
    </AuthScreen>
  );
}
export function SecurityInfo() {
  return (
    <Card title="Autenticação em duas etapas">
      Confirme o segundo fator ao entrar na plataforma. Guarde os códigos de recuperação fora do
      painel.<Btn to="/conta">Minha conta</Btn>
    </Card>
  );
}
export function GithubAccount() {
  return (
    <>
      <Title>Conta GitHub</Title>
      <ProviderAccount provider="github" />
    </>
  );
}

export function LinkedAccounts() {
  return (
    <>
      <Title caption="Gerencie as contas que você pode usar para entrar no Teraploy.">
        Contas vinculadas
      </Title>
      <ProviderAccount provider="github" />
      <ProviderAccount provider="gitlab" />
    </>
  );
}

function ProviderAccount({ provider }: { provider: OAuthProvider }) {
  const path = provider + "/account";
  const name = oauthProviders[provider].name;
  const query = useResource<{ login?: string; connected: boolean }>(path);
  const { run, error, busy } = useTask();
  return (
    <Card title={name}>
      {query.error ? (
        message(query.error)
      ) : query.data?.login ? (
        <>
          <p>Vinculada a @{query.data.login}</p>
          {provider === "github" && (
            <>
              <p className="text-sm text-muted-foreground">
                Autorize o Teraploy no GitHub para consultar os repositórios que sua conta pode
                acessar.
              </p>
              <button
                disabled={busy}
                className={query.data.connected ? secondary : primary}
                onClick={() => run(() => oauth("github", { purpose: "repositories" }))}
              >
                {query.data.connected ? "Renovar acesso aos repositórios" : "Conectar repositórios"}
              </button>
            </>
          )}
          <details>
            <summary className="cursor-pointer">Desvincular conta</summary>
            <form
              className="space-y-3"
              onSubmit={(e) => {
                e.preventDefault();
                const password = String(new FormData(e.currentTarget).get("password"));
                void run(() => write(path, { password }, "DELETE"));
              }}
            >
              <label>
                Confirme a senha do Teraploy
                <input
                  type="password"
                  name="password"
                  className="tp-field"
                  autoComplete="current-password"
                  required
                />
              </label>
              <button className={secondary} disabled={busy}>
                Desvincular {name}
              </button>
            </form>
          </details>
          <p className="text-sm">
            Você pode revogar a autorização nas configurações de aplicações do {name}.
          </p>
        </>
      ) : query.data ? (
        <form
          className="space-y-3"
          onSubmit={(e) => {
            e.preventDefault();
            const password = String(new FormData(e.currentTarget).get("password"));
            void run(() => oauth(provider, { purpose: "link", password }));
          }}
        >
          <label>
            Confirme a senha do Teraploy
            <input
              name="password"
              required
              type="password"
              autoComplete="current-password"
              className="tp-field"
            />
          </label>
          <button className={primary} disabled={busy}>
            Vincular {name}
          </button>
        </form>
      ) : (
        "Consultando vínculo…"
      )}
      {error && <p role="alert">{error}</p>}
    </Card>
  );
}
