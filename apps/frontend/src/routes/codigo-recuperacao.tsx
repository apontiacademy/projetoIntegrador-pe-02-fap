import { createFileRoute, redirect } from "@tanstack/react-router";
export const Route = createFileRoute("/codigo-recuperacao")({
  beforeLoad: () => {
    throw redirect({ to: "/" });
  },
});
