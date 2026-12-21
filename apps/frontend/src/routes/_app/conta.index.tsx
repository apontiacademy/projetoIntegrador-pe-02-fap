import { meta } from "@/lib/page-meta";
import { usePanel } from "@/api/live";
import { createFileRoute } from "@tanstack/react-router";
import { Monitor, Moon, Sun } from "lucide-react";
import { useState, type FormEvent } from "react";
import { Btn, Card, Title } from "@/components/tp/ui";
import { useProfileName, saveProfileName } from "@/components/tp/profile";

import { fonts, sizes, saveTypography, useTypography, type Typography } from "@/lib/typography";
import { saveThemePreference, useThemePreference, type ThemePreference } from "@/lib/theme";

export const Route = createFileRoute("/_app/conta/")({
  head: () => meta("Configurações da conta", "Perfil, aparência e acesso à Teraploy."),
  component: Account,
});

const themes = [
  { value: "system", label: "Sistema", icon: Monitor },
  { value: "light", label: "Claro", icon: Sun },
  { value: "dark", label: "Noturno", icon: Moon },
] as const;

function ThemePreview({ theme }: { theme: ThemePreference }) {
  // Sistema exibe as duas paletas sobre a mesma miniatura do painel.
  const palettes = theme === "system" ? ["light", "dark"] : [theme];
  return (
    <span
      aria-hidden="true"
      className="relative block h-12 w-16 shrink-0 overflow-hidden rounded border border-border @min-[28rem]:h-20 @min-[28rem]:w-full"
    >
      {palettes.map((palette, index) => (
        <span
          key={palette}
          className={`absolute inset-0 flex bg-background ${palette === "dark" ? "tp-preview-dark" : "tp-preview-light"} ${index === 1 ? "[clip-path:polygon(57%_0,100%_0,100%_100%,43%_100%)]" : ""}`}
        >
          <span className="flex w-1/5 flex-col gap-1 bg-panel px-1.5 pt-2.5">
            <span className="mb-1 h-1 w-3/4 rounded-full bg-panel-accent" />
            <span className="h-0.5 rounded-full bg-panel-muted" />
            <span className="h-0.5 w-2/3 rounded-full bg-panel-muted" />
          </span>
          <span className="flex min-w-0 flex-1 flex-col justify-center gap-1.5 px-2">
            <span className="h-1 w-1/3 rounded-full bg-foreground" />
            <span className="flex items-center justify-between rounded-sm bg-panel px-1.5 py-1.5">
              <span className="h-0.5 w-1/2 bg-panel-foreground" />
              <span className="size-1 rounded-full bg-status-ok" />
            </span>
            <span className="h-1.5 rounded-sm border border-border bg-card" />
          </span>
        </span>
      ))}
    </span>
  );
}

function Account() {
  const { me } = usePanel();
  const name = useProfileName();
  const [draft, edit] = useState<string | null>(null);
  const currentTheme = useThemePreference();
  const typography = useTypography();
  const [draftType, setDraftType] = useState<Partial<Typography>>({});
  const font = fonts.find((item) => item.id === (draftType.font ?? typography.font))!;
  const size = draftType.size ?? typography.size;
  const typographyChanged = font.id !== typography.font || size !== typography.size;
  const [draftTheme, selectTheme] = useState<ThemePreference | null>(null);
  const [feedback, setFeedback] = useState("");
  const value = draft ?? name;
  const selected = draftTheme ?? currentTheme;
  const changed = value.trim() !== name || selected !== currentTheme || typographyChanged;

  function save(event: FormEvent) {
    event.preventDefault();
    const displayName = value.trim();
    if (!displayName || !changed) return;
    let nameSaved = true;
    try {
      if (displayName !== name) saveProfileName(displayName, me.user.id);
    } catch {
      nameSaved = false;
    }
    if (nameSaved) edit(null);
    const themeSaved = selected === currentTheme || saveThemePreference(selected);
    const typeSaved = !typographyChanged || saveTypography({ font: font.id, size });
    setDraftType({});
    selectTheme(null);
    setFeedback(
      !nameSaved
        ? "O navegador não permitiu salvar o nome de exibição."
        : themeSaved && typeSaved
          ? "Configuração salva."
          : "Preferências aplicadas nesta sessão. O armazenamento do navegador está indisponível.",
    );
  }

  return (
    <>
      <Title caption="Perfil, aparência e acesso">Configurações da conta</Title>
      <form onSubmit={save} onChange={() => setFeedback("")} className="space-y-5">
        <Card title="Perfil">
          <div className="grid max-w-3xl gap-4 sm:grid-cols-2">
            <label className="grid gap-2 text-sm">
              Nome de exibição nesta sessão
              <input
                required
                name="displayName"
                autoComplete="nickname"
                maxLength={64}
                value={value}
                onChange={(e) => edit(e.target.value)}
                className="tp-field"
              />
            </label>
            <div className="grid content-start gap-2 text-sm">
              <span>E-mail de acesso</span>
              <span className="wrap-anywhere py-2.5 text-muted-foreground">{me.user.email}</span>
            </div>
          </div>
        </Card>
        <Card title="Aparência">
          <fieldset className="@container min-w-0">
            <legend className="mb-3 text-sm font-medium">Tema deste navegador</legend>
            <div className="grid gap-3 @min-[28rem]:grid-cols-3">
              {themes.map(({ value: theme, label, icon: Icon }) => {
                return (
                  <label
                    key={theme}
                    className="grid min-w-0 cursor-pointer grid-cols-[auto_auto_minmax(0,1fr)_auto] items-center gap-2 rounded-md @min-[28rem]:grid-cols-[auto_minmax(0,1fr)_auto] border border-border p-3 hover:bg-muted has-checked:border-primary has-checked:bg-primary/5 has-focus-visible:outline-2 has-focus-visible:outline-ring"
                  >
                    <span className="@min-[28rem]:col-span-3">
                      <ThemePreview theme={theme} />
                    </span>
                    <Icon aria-hidden size={16} />
                    <span className="flex-1 text-sm font-medium">{label}</span>
                    <input
                      type="radio"
                      className="size-4 accent-primary"
                      name="tema"
                      value={theme}
                      checked={selected === theme}
                      onChange={() => selectTheme(theme)}
                    />
                  </label>
                );
              })}
            </div>
            <p className="mt-3 text-sm text-muted-foreground">
              O modo Sistema acompanha o tema do dispositivo.
            </p>
          </fieldset>
          <fieldset className="min-w-0 space-y-3 border-t border-border pt-4">
            <legend className="sr-only">Preferências de leitura</legend>
            <div className="grid max-w-xl gap-3 sm:grid-cols-2">
              <label className="grid min-w-0 gap-1.5 text-sm font-medium">
                Fonte da interface
                <select
                  className="tp-field"
                  value={font.id}
                  onChange={(event) => {
                    const next = fonts.find((item) => item.id === event.target.value);
                    if (next) setDraftType((previous) => ({ ...previous, font: next.id }));
                  }}
                >
                  {fonts.map((item) => (
                    <option key={item.id} value={item.id}>
                      {item.label}
                    </option>
                  ))}
                </select>
              </label>
              <label className="grid min-w-0 gap-1.5 text-sm font-medium">
                Tamanho do texto
                <select
                  className="tp-field"
                  value={size}
                  onChange={(event) => {
                    const next = sizes.find((item) => item === Number(event.target.value));
                    if (next) setDraftType((previous) => ({ ...previous, size: next }));
                  }}
                >
                  {sizes.map((item) => (
                    <option key={item} value={item}>
                      {item.toLocaleString("pt-BR")}%{item === 100 ? " (padrão)" : ""}
                    </option>
                  ))}
                </select>
              </label>
            </div>
            <div className="rounded-md border border-border bg-background p-4">
              <p className="mb-1 text-xs font-medium text-muted-foreground">Prévia de leitura</p>
              <p
                style={{
                  fontFamily: font.family,
                  fontSize: size / typography.size + "rem",
                  lineHeight: 1.5,
                }}
              >
                A versão do projeto está pronta para publicar.
              </p>
            </div>
          </fieldset>
        </Card>
        <Card title="Acesso e segurança">
          <div className="divide-y divide-border">
            <div className="flex flex-wrap items-center justify-between gap-3 pb-4">
              <p className="text-sm">Contas vinculadas</p>
              <Btn to="/conta/vinculada">Gerenciar conexões</Btn>
            </div>
            <div className="flex flex-wrap items-center justify-between gap-3 pt-4">
              <p className="text-sm">Autenticação em duas etapas</p>
              <Btn to="/conta/mfa">Sobre o 2FA</Btn>
            </div>
          </div>
        </Card>
        <div className="flex flex-wrap items-center justify-end gap-3">
          <span role="status" className="text-sm text-muted-foreground">
            {feedback || (changed ? "Alterações pendentes." : "")}
          </span>
          <button
            type="submit"
            disabled={!value.trim() || !changed}
            className="tp-button bg-primary text-primary-foreground hover:bg-primary/90"
          >
            Salvar configurações
          </button>
        </div>
      </form>
    </>
  );
}
