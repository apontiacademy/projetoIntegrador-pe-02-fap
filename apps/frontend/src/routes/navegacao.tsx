import { meta } from "@/lib/page-meta";
import { nav } from "@/lib/panel-navigation";
import { BackLink } from "@/components/tp/back-link";
import { message, useResource, type Me } from "@/api/live";
import { ApiError } from "@/api/http-client";
import { createFileRoute } from "@tanstack/react-router";
import { Btn, Card, Logo, Title } from "@/components/tp/ui";

export const Route = createFileRoute("/navegacao")({
  head: () => meta("Navegação", "Menu de navegação da Teraploy."),

  component: Page,
});

function Page() {
  const { data, error, refetch } = useResource<Me>("auth/me");
  if (error)
    return (
      <main className="p-5">
        <Card title="Não foi possível abrir o menu">
          <p role="alert">{message(error)}</p>
          {error instanceof ApiError && error.status === 401 ? (
            <Btn to="/" kind="primary">
              Acessar minha conta
            </Btn>
          ) : (
            <button
              type="button"
              className="tp-button bg-primary text-primary-foreground"
              onClick={() => void refetch()}
            >
              Tentar novamente
            </button>
          )}
        </Card>
      </main>
    );
  if (!data)
    return (
      <p role="status" className="p-5">
        Carregando menu…
      </p>
    );
  return (
    <div className="min-h-screen space-y-4 bg-background p-5">
      <div className="flex items-center justify-between rounded-lg border border-panel-line bg-panel p-5">
        <Logo />
      </div>
      <BackLink />
      <Title>Navegação</Title>
      {nav
        .filter(
          ([label]) =>
            data.user.admin ||
            label !== "Auditoria" ||
            data.teams.some((t) => t.capabilities?.includes("audit.read")),
        )
        .map(([label, to]) => (
          <Btn key={label} to={to} wide>
            {label}
          </Btn>
        ))}
      {data.user.admin && (
        <nav aria-label="Gestão da plataforma" className="border-t border-border pt-4">
          <Btn to="/administracao" wide>
            Administração
          </Btn>
        </nav>
      )}
    </div>
  );
}
