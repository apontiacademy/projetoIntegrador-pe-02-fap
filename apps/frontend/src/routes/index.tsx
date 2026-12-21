import { meta } from "@/lib/page-meta";
import { createFileRoute, Link, useLocation } from "@tanstack/react-router";
import { Github, Gitlab } from "lucide-react";
import { AuthScreen, Btn } from "@/components/tp/ui";

export const Route = createFileRoute("/")({
  head: () => meta("Acessar", "Use a conta com que você aceitou o convite da equipe."),
  component: Page,
});

import { useEffect, useRef, useState } from "react";
import {
  write,
  oauth,
  oauthProviders,
  primary,
  secondary,
  useTask,
  type OAuthProvider,
} from "@/api/live";
import { PasswordInput } from "@/components/tp/identity";
import { TotpSetup } from "@/components/tp/totp-setup";
type Result = {
  step: string;
  setupRequired?: boolean;
  emailAvailable?: boolean;
  challenge?: string;
  recoveryCodes?: string[];
  githubInvitation?: boolean;
};
function Page() {
  const search = useLocation({ select: (location) => location.searchStr });
  const [oauthReturn] = useState<OAuthProvider | null>(() => {
    const params = new URLSearchParams(search);
    if (!params.has("state") && !params.has("error")) return null;
    return params.get("provider") === "gitlab" ? "gitlab" : "github";
  });
  const [mfa, setMfa] = useState<Result>(),
    [otpauthUri, setOtpauthUri] = useState(""),
    [codes, setCodes] = useState<string[]>([]);
  const [useEmail, setUseEmail] = useState(false);
  const [emailSent, setEmailSent] = useState(false);
  const { busy, error, run } = useTask();
  const [denied, setDenied] = useState(false);

  const once = useRef(false);
  const afterMfa = mfa?.githubInvitation ? "/conta/vinculada" : "/projetos";
  async function finish(result: Result) {
    if (result.step === "mfa") {
      setMfa(result);
      if (result.setupRequired) {
        const data = await write<{ otpauthUri: string }>("auth/mfa/setup", {
          challenge: result.challenge,
        });
        setOtpauthUri(data.otpauthUri);
      }
    } else if (result.recoveryCodes) {
      setOtpauthUri("");
      setCodes(result.recoveryCodes);
    } else if (result.step === "repositoriesConnected") {
      window.location.replace("/repositorios");
    } else if (result.step === "linked") {
      window.location.replace("/conta/vinculada");
    } else {
      window.location.replace(afterMfa);
    }
  }
  useEffect(() => {
    if (once.current) return;
    once.current = true;
    const params = new URLSearchParams(window.location.search);
    const code = params.get("code"),
      state = params.get("state");
    if (oauthReturn) {
      window.history.replaceState(history.state, "", "/");
      if (code && state)
        void run(async () =>
          finish(await write<Result>(oauthReturn + "/complete", { code, state })),
        );
      else setDenied(true);
    }
  }, []); // eslint-disable-line react-hooks/exhaustive-deps
  if (oauthReturn && !mfa && !codes.length && !error && !denied) {
    return (
      <main className="grid min-h-screen place-items-center bg-background p-5">
        <p role="status">Concluindo autorização com {oauthProviders[oauthReturn].name}…</p>
      </main>
    );
  }
  return (
    <AuthScreen
      heading={
        codes.length
          ? "Códigos de recuperação"
          : mfa
            ? "Verificação em duas etapas"
            : "Acessar minha conta"
      }
      desc={
        codes.length
          ? "Guarde estes códigos em local seguro. Cada código pode ser usado uma vez."
          : mfa
            ? "Confirme o segundo fator para concluir o acesso."
            : ""
      }
    >
      {error && <p role="alert">{error}</p>}
      {denied && oauthReturn && (
        <p role="alert">A autorização do {oauthProviders[oauthReturn].name} foi cancelada.</p>
      )}
      {codes.length ? (
        <>
          <ul className="divide-y divide-border rounded-md border border-border bg-card px-4">
            {codes.map((c) => (
              <li key={c} className="py-2.5 font-mono text-sm break-all">
                {c}
              </li>
            ))}
          </ul>
          <Btn to={afterMfa} kind="primary" wide>
            Guardei os códigos
          </Btn>
          {mfa?.githubInvitation && (
            <p className="text-sm text-muted-foreground">
              Na próxima tela, você poderá autorizar o acesso aos seus repositórios do GitHub.
            </p>
          )}
        </>
      ) : mfa ? (
        <form
          className="space-y-4"
          aria-busy={busy}
          onSubmit={(e) => {
            e.preventDefault();
            const code = String(new FormData(e.currentTarget).get("code")).trim();
            const endpoint = useEmail
              ? "auth/mfa/email/verify"
              : mfa.setupRequired
                ? "auth/mfa/confirm"
                : "auth/mfa/verify";
            void run(async () =>
              finish(
                await write<Result>(endpoint, {
                  code,
                  challenge: mfa.challenge,
                }),
              ),
            );
          }}
        >
          {mfa.emailAvailable && (
            <div className="grid grid-cols-2 gap-2" role="group" aria-label="Método de verificação">
              <button
                type="button"
                className={useEmail ? secondary : primary}
                aria-pressed={!useEmail}
                disabled={busy}
                onClick={() => setUseEmail(false)}
              >
                Autenticador
              </button>
              <button
                type="button"
                className={useEmail ? primary : secondary}
                aria-pressed={useEmail}
                disabled={busy}
                onClick={() => setUseEmail(true)}
              >
                E-mail
              </button>
            </div>
          )}
          {useEmail && (
            <>
              <button
                type="button"
                className={secondary + " w-full"}
                disabled={busy}
                onClick={() =>
                  void run(async () => {
                    await write("auth/mfa/email/send", { challenge: mfa.challenge });
                    setEmailSent(true);
                  })
                }
              >
                {emailSent ? "Reenviar código por e-mail" : "Enviar código por e-mail"}
              </button>
              {emailSent && <p role="status">Confira sua caixa de entrada.</p>}
            </>
          )}
          {!useEmail && otpauthUri && <TotpSetup uri={otpauthUri} />}
          {(useEmail ? emailSent : !mfa.setupRequired || otpauthUri) && (
            <>
              <label className="grid gap-2 text-sm font-medium">
                {useEmail || mfa.setupRequired
                  ? "Código de seis dígitos"
                  : "Código do autenticador ou de recuperação"}
                <input
                  key={useEmail ? "email" : "app"}
                  name="code"
                  inputMode={useEmail || mfa.setupRequired ? "numeric" : "text"}
                  pattern={useEmail || mfa.setupRequired ? "[0-9]{6}" : undefined}
                  autoComplete="one-time-code"
                  required
                  disabled={busy}
                  maxLength={useEmail || mfa.setupRequired ? 6 : 43}
                  className="tp-field"
                />
              </label>
              <button className={primary + " w-full min-h-12"} disabled={busy}>
                {busy ? "Verificando…" : "Confirmar acesso"}
              </button>
            </>
          )}
          <a className="tp-button w-full text-primary hover:underline" href="/">
            Recomeçar
          </a>
        </form>
      ) : (
        <form
          className="space-y-4"
          aria-busy={busy}
          onSubmit={(e) => {
            e.preventDefault();
            const data = new FormData(e.currentTarget);
            void run(async () =>
              finish(await write<Result>("auth/login", Object.fromEntries(data))),
            );
          }}
        >
          <label className="grid gap-2 text-sm">
            E-mail
            <input
              required
              className="tp-field"
              placeholder="voce@empresa.com"
              type="email"
              name="email"
              autoComplete="username"
              maxLength={254}
            />
          </label>
          <div className="grid gap-2 text-sm">
            <div className="flex flex-wrap items-baseline justify-between gap-2">
              <label htmlFor="login-password">Senha</label>
              <Link to="/recuperar" className="text-primary hover:underline">
                Esqueci minha senha
              </Link>
            </div>
            <PasswordInput id="login-password" />
          </div>
          <button className={primary + " w-full min-h-12"} disabled={busy}>
            {busy ? "Entrando…" : "Entrar"}
          </button>
          <div className="flex items-center gap-3 py-1 text-xs text-muted-foreground before:h-px before:flex-1 before:bg-border after:h-px after:flex-1 after:bg-border">
            ou continue com
          </div>
          <div className="grid grid-cols-2 gap-3">
            <button
              type="button"
              aria-label="Entrar com GitHub"
              className={secondary + " gap-2 px-2"}
              disabled={busy}
              onClick={() => run(() => oauth("github", { purpose: "login" }))}
            >
              <Github size={18} aria-hidden /> GitHub
            </button>
            <button
              type="button"
              aria-label="Entrar com GitLab"
              className={secondary + " gap-2 px-2"}
              disabled={busy}
              onClick={() => run(() => oauth("gitlab", { purpose: "login" }))}
            >
              <Gitlab size={18} className="text-orange-500" aria-hidden /> GitLab
            </button>
          </div>
        </form>
      )}
    </AuthScreen>
  );
}
