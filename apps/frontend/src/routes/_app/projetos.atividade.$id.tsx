import { createFileRoute } from "@tanstack/react-router";
import { Deployment, type ProjectTab } from "@/components/tp/deployment";
export const Route = createFileRoute("/_app/projetos/atividade/$id")({
  validateSearch: (search): { aba?: ProjectTab } => {
    const tab = search["aba"];
    return tab === "variaveis" || tab === "configuracoes" || tab === "logs" ? { aba: tab } : {};
  },
  component: Detail,
});
function Detail() {
  const { id } = Route.useParams();
  const { aba = "historico" } = Route.useSearch();
  const navigate = Route.useNavigate();
  return (
    <Deployment
      key={id}
      id={id}
      selectedTab={aba}
      onTabChange={(tab) => {
        if (tab === aba) return;
        void navigate({
          search: tab === "historico" ? {} : { aba: tab },
          state: (state) => state,
          resetScroll: false,
        });
      }}
    />
  );
}
