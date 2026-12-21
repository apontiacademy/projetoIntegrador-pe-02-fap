import { createFileRoute, redirect } from "@tanstack/react-router";
export const Route = createFileRoute("/_app/projetos/viewer")({
  beforeLoad: () => {
    throw redirect({ to: "/projetos" });
  },
});
