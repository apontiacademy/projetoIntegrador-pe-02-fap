import { createFileRoute, redirect } from "@tanstack/react-router";
export const Route = createFileRoute("/_app/projetos/filtrar")({
  beforeLoad: () => {
    throw redirect({ to: "/projetos" });
  },
});
