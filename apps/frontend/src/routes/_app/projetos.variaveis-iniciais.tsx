import { meta } from "@/lib/page-meta";
import { createFileRoute } from "@tanstack/react-router";
import { Btn, Title } from "@/components/tp/ui";
import { EnvEditor } from "@/components/tp/env-editor";
import { useDraft } from "@/hooks/useDraft";

export const Route = createFileRoute("/_app/projetos/variaveis-iniciais")({
  head: () => meta("Variáveis de ambiente", "Configuração do ambiente do novo projeto."),
  component: Page,
});
function Page() {
  const { env, setEnv } = useDraft();
  return (
    <>
      <Title caption="Novo projeto">Variáveis de ambiente</Title>
      <EnvEditor entries={env} setEntries={setEnv} />
      {env.length > 0 && (
        <Btn to="/projetos/novo" kind="primary">
          Concluir configuração
        </Btn>
      )}
    </>
  );
}
