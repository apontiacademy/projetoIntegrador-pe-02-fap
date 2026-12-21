import { nav } from "@/lib/panel-navigation";
import { Link, useLocation, type LinkProps } from "@tanstack/react-router";
import type { ReactNode } from "react";

import { BackLink } from "./back-link";
import { useNavigationTrail } from "@/hooks/useNavigationTrail";
import { LogOut, Menu, Settings, Shield } from "lucide-react";
import { useProfileName } from "./profile";
import { signOut, usePanel } from "@/api/live";

export type To = NonNullable<LinkProps["to"]>;

export function Logo({ large = false }: { large?: boolean }) {
  return (
    <span className={`tp-wordmark ${large ? "tp-wordmark-hero" : ""}`}>
      <span className="me-[0.12em] text-panel-accent" aria-hidden="true">
        &gt;
      </span>
      Tera<span className="text-panel-accent">ploy</span>
    </span>
  );
}

type Kind = "primary" | "secondary" | "ghost" | "danger" | "nav";
const kinds: Record<Kind, string> = {
  primary: "bg-primary text-primary-foreground hover:bg-primary/90",
  secondary: "bg-card text-foreground border border-input hover:bg-muted",
  ghost: "text-primary hover:bg-primary/10",
  danger: "bg-destructive text-destructive-foreground hover:bg-destructive/90",
  nav: "text-panel-muted hover:bg-panel-raised hover:text-panel-foreground justify-start",
};

export function Btn({
  to,
  children,
  kind = "secondary",
  wide = false,
}: {
  to: To;
  children: ReactNode;
  kind?: Kind;
  wide?: boolean;
}) {
  const navigationTrail = useNavigationTrail();
  return (
    <Link
      state={{ navigationTrail }}
      to={to}
      className={`tp-button ${kinds[kind]} ${wide ? "w-full" : ""}`}
    >
      {children}
    </Link>
  );
}

export function Actions({ children }: { children: ReactNode }) {
  return <div className="flex flex-col gap-3 sm:flex-row sm:flex-wrap">{children}</div>;
}

export function LoadingRows({ label }: { label: string }) {
  return (
    <div role="status" className="space-y-5 rounded-lg border border-border bg-card p-5">
      <span className="sr-only">{label}</span>
      <div aria-hidden="true" className="space-y-5 motion-safe:animate-pulse">
        <div className="h-4 w-1/2 rounded bg-muted" />
        <div className="h-4 w-2/3 rounded bg-muted" />
        <div className="h-4 w-1/3 rounded bg-muted" />
      </div>
    </div>
  );
}

export function Title({ children, caption }: { children: ReactNode; caption?: string }) {
  return (
    <header className="space-y-1">
      <h1 className="wrap-anywhere hyphens-auto text-3xl font-bold tracking-tight text-foreground">
        <span className="text-primary" aria-hidden>
          &gt;{" "}
        </span>
        {children}
      </h1>
      {caption && <p className="max-w-prose text-sm leading-6 text-muted-foreground">{caption}</p>}
    </header>
  );
}

export function Field({
  label,
  placeholder,
  value,
  type = "text",
}: {
  label: string;
  placeholder?: string;
  value?: string;
  type?: string;
}) {
  const id = label.toLowerCase().replace(/[^a-z0-9]+/g, "-");
  return (
    <div className="space-y-2">
      <label htmlFor={id} className="block text-sm font-medium text-foreground">
        {label}
      </label>
      <input
        id={id}
        type={type}
        placeholder={placeholder}
        defaultValue={value}
        className="tp-field"
      />
    </div>
  );
}

export function Card({
  children,
  dark = false,
  title,
}: {
  children: ReactNode;
  dark?: boolean;
  title?: string;
}) {
  return (
    <section
      className={
        dark
          ? "dark-surface space-y-3.5 rounded-lg border border-panel-line bg-panel p-5 text-panel-foreground"
          : "space-y-3.5 rounded-lg border border-border bg-card p-5"
      }
    >
      {title && (
        <h2
          className={`text-xs font-medium uppercase tracking-wider ${dark ? "text-panel-accent" : "text-muted-foreground"}`}
        >
          {title}
        </h2>
      )}
      {children}
    </section>
  );
}

export function Badge({
  children,
  tone = "ok",
}: {
  children: ReactNode;
  tone?: "ok" | "warn" | "bad";
}) {
  const c = { ok: "text-status-ok", warn: "text-status-warn", bad: "text-status-bad" }[tone];
  return (
    <span
      className={`inline-flex items-center gap-2 rounded-md bg-panel px-2.5 py-1 text-sm font-medium ${c}`}
    >
      <span className="size-2 rounded-full bg-current" aria-hidden />
      {children}
    </span>
  );
}

export function DataTable({
  heads,
  rows,
  linkFirst,
}: {
  heads: string[];
  rows: [string, ...ReactNode[]][];
  linkFirst?: Record<string, To>;
}) {
  const cols = { gridTemplateColumns: `repeat(${heads.length}, minmax(0, 1fr))` };
  return (
    <section className="overflow-hidden rounded-lg border border-border bg-card">
      <div className="hidden gap-3 border-b border-border px-5 py-3 md:grid" style={cols}>
        {heads.map((h) => (
          <span key={h} className="text-xs font-medium text-muted-foreground">
            {h}
          </span>
        ))}
      </div>
      {rows.map((row) => (
        <div
          key={row[0]}
          className="grid gap-1 border-b border-border px-5 py-4 last:border-0 md:gap-3 md:[grid-template-columns:var(--cols)]"
          style={{ ["--cols" as string]: cols.gridTemplateColumns }}
        >
          {row.map((cell, i) => {
            const to = i === 0 ? linkFirst?.[row[0]] : undefined;
            return (
              <span
                key={i}
                className={`min-w-0 text-sm ${i === 0 ? "font-medium text-foreground" : "text-muted-foreground md:text-foreground"}`}
              >
                {i > 0 && <span className="text-muted-foreground md:hidden">{heads[i]} · </span>}
                {to ? (
                  <Link to={to} className="text-primary hover:underline">
                    {cell}
                  </Link>
                ) : (
                  cell
                )}
              </span>
            );
          })}
        </div>
      ))}
    </section>
  );
}

export function Steps({ items }: { items: [string, string, "ok" | "current" | "wait"][] }) {
  return (
    <ol className="space-y-4">
      {items.map(([a, b, s]) => (
        <li key={a} className="flex items-start gap-3.5">
          <span
            className={`mt-1.5 size-2.5 shrink-0 rounded-full ${s === "ok" ? "bg-status-ok" : s === "wait" ? "bg-panel-line" : "bg-panel-accent animate-pulse"}`}
            aria-hidden
          />
          <div className="min-w-0">
            <p className="font-medium">{a}</p>
            <p className="text-[0.8125rem] text-panel-muted">{b}</p>
          </div>
        </li>
      ))}
    </ol>
  );
}

const tabs: [string, To][] = [
  ["Visão geral", "/projeto"],
  ["Variáveis", "/projeto/variaveis"],
  ["Histórico", "/projeto/historico"],
  ["Logs", "/projeto/logs"],
  ["Configurações", "/projeto/configuracoes"],
];
export function ProjectTabs() {
  const navigationTrail = useNavigationTrail();
  return (
    <nav aria-label="Abas do projeto" className="flex flex-wrap gap-2">
      {tabs.map(([label, to]) => (
        <Link
          key={label}
          state={{ navigationTrail }}
          to={to}
          activeOptions={{ exact: true, includeSearch: false }}
          className="tp-button border border-input bg-card text-foreground hover:bg-muted"
          activeProps={{ className: "!bg-panel !text-panel-foreground !border-panel" }}
        >
          {label}
        </Link>
      ))}
    </nav>
  );
}

export function Shell({ children }: { children: ReactNode }) {
  const { pathname } = useLocation();
  const navigationTrail = useNavigationTrail();
  const name = useProfileName();
  const parts = name.trim().split(/\s+/u);
  const initials = (parts.length > 1 ? [parts[0]!, parts[parts.length - 1]!] : parts)
    .map((part) => Array.from(part)[0])
    .join("")
    .toLocaleUpperCase("pt-BR");
  const { me, team, can } = usePanel();
  const role = me.user.admin ? "ADMIN" : team?.leader ? "Líder" : (team?.role ?? "Membro");
  const items = nav.filter(([label]) => label !== "Auditoria" || can("audit.read"));
  return (
    <div className="min-h-screen bg-background md:flex">
      <aside className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-1 bg-panel px-4 py-2 md:sticky md:top-0 md:flex md:h-dvh md:w-64 xl:w-72 md:shrink-0 md:flex-col md:items-stretch md:gap-4 md:overflow-y-auto md:p-4">
        <Link to="/projetos">
          <Logo />
        </Link>
        <Link
          state={{ navigationTrail }}
          to="/navegacao"
          aria-label="Abrir menu de navegação"
          title="Abrir menu"
          className="inline-flex size-11 items-center justify-center rounded-md text-panel-foreground hover:bg-panel-raised focus-visible:outline-2 focus-visible:outline-ring md:hidden"
        >
          <Menu size={22} aria-hidden />
        </Link>
        <div className="hidden md:block md:h-px md:bg-panel-line" />
        <nav className="hidden flex-col gap-1 md:flex" aria-label="Principal">
          {items.map(([label, to, prefix]) => {
            const active = pathname.startsWith(prefix);
            return (
              <Link
                key={label}
                to={to}
                aria-current={active ? "page" : undefined}
                className={`rounded-md px-4 py-3 text-sm font-medium transition-colors ${active ? "bg-panel-foreground text-panel" : "text-panel-muted hover:bg-panel-raised hover:text-panel-foreground"}`}
              >
                {label}
              </Link>
            );
          })}
        </nav>
        <div className="col-span-2 min-w-0 md:mt-auto">
          {me.user.admin && (
            <nav
              aria-label="Gestão da plataforma"
              className="hidden border-t border-panel-line py-3 md:block"
            >
              <Link
                to="/administracao"
                activeOptions={{ exact: true }}
                activeProps={{
                  className: "bg-panel-raised text-panel-foreground",
                  "aria-current": "page",
                }}
                className="flex min-h-11 items-center gap-2.5 rounded-md px-3 text-sm font-medium text-panel-muted hover:bg-panel-raised hover:text-panel-foreground focus-visible:outline-2 focus-visible:outline-ring"
              >
                <Shield size={18} aria-hidden />
                Administração
              </Link>
            </nav>
          )}
          <div className="grid min-w-0 grid-cols-[minmax(0,1fr)_auto] items-center gap-1 border-t border-panel-line pt-1 md:grid-cols-1 md:pt-3">
            <Link
              state={{ navigationTrail }}
              to="/conta"
              aria-label={`Configurações da conta de ${name}`}
              activeProps={{ className: "bg-panel-raised text-panel-foreground" }}
              className="flex min-h-11 min-w-0 items-center gap-2.5 rounded-md px-3 py-2 text-panel-foreground hover:bg-panel-raised focus-visible:outline-2 focus-visible:outline-ring"
            >
              <span
                aria-hidden
                className="inline-flex size-8 shrink-0 items-center justify-center rounded-full border border-panel-line bg-panel-raised text-xs font-bold text-panel-accent"
              >
                {initials}
              </span>
              <span className="min-w-0 flex-1">
                <span className="block truncate text-sm font-medium" title={name}>
                  {name}
                </span>
                <small className="block text-panel-accent">{role}</small>
              </span>
              <Settings size={18} className="shrink-0" aria-hidden />
            </Link>
            <button
              type="button"
              onClick={signOut}
              className="flex min-h-11 items-center gap-2.5 rounded-md px-3 text-sm font-medium text-status-bad hover:bg-status-bad/10 focus-visible:outline-2 focus-visible:outline-ring"
            >
              <LogOut size={18} aria-hidden /> Sair
            </button>
          </div>
        </div>
      </aside>
      <main className="min-w-0 flex-1 space-y-3 p-5 md:p-10">
        <div className="mx-auto max-w-7xl empty:hidden md:[&>div]:-ml-8">
          <BackLink />
        </div>
        <div className="mx-auto max-w-7xl space-y-5">{children}</div>
      </main>
    </div>
  );
}

export function AuthScreen({
  heading,
  desc,
  children,
}: {
  heading: string;
  desc: string;
  children?: ReactNode;
}) {
  return (
    <div className="flex min-h-screen items-center justify-center bg-background p-5 md:p-8">
      <div className="w-full max-w-[950px]">
        <div className="grid gap-6 md:grid-cols-[minmax(0,480px)_minmax(0,410px)] md:items-center md:gap-14">
          <aside className="space-y-6 rounded-lg border border-panel-line bg-panel p-6 text-panel-foreground md:min-h-[464px]">
            <Logo large />
            <div className="hidden space-y-6 md:block">
              <p className="text-3xl font-bold">Da revisão à produção</p>
              <div className="space-y-4 rounded-lg border border-panel-line p-5">
                <p className="text-xs font-medium uppercase tracking-wider text-panel-accent">
                  Esteira de publicação
                </p>
                <Steps
                  items={[
                    ["Commit recebido", "develop   /   e9cd0e5", "ok"],
                    ["Build verificado", "Imagem pronta para publicar", "ok"],
                    ["Publicação na VPS", "Conferindo a saúde da versão", "current"],
                  ]}
                />
              </div>
            </div>
          </aside>
          <div className="min-w-0 space-y-6 [font-family:Inter,system-ui,sans-serif] [&>a.tp-button]:min-h-12 [&_[role=alert]]:text-sm [&_[role=alert]]:text-destructive">
            <header className="space-y-2">
              <h1 className="text-3xl font-bold tracking-tight text-foreground">{heading}</h1>
              {desc && <p className="text-sm leading-6 text-muted-foreground">{desc}</p>}
            </header>
            {children}
          </div>
        </div>
      </div>
    </div>
  );
}
