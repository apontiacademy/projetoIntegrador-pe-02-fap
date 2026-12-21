import { createFileRoute, redirect } from "@tanstack/react-router";
export const Route = createFileRoute("/verificacao")({
  beforeLoad: () => {
    throw redirect({ to: "/" });
  },
});
