import { createFileRoute, redirect } from "@tanstack/react-router";
export const Route = createFileRoute("/_app/projeto/remover-variavel")({
  validateSearch: (s: Record<string, unknown>) => ({
    id: typeof s["id"] === "string" ? s["id"] : undefined,
  }),
  beforeLoad: ({ search }) => {
    if (search.id)
      throw redirect({
        to: "/projetos/atividade/$id",
        params: { id: search.id },
        search: { aba: "variaveis" },
        replace: true,
      });
    throw redirect({ to: "/projetos", replace: true });
  },
});
