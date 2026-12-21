import { createFileRoute } from "@tanstack/react-router";
import { Audit } from "@/components/tp/members";
export const Route = createFileRoute("/_app/auditoria")({
  validateSearch: (search): { cursor?: string | undefined; evento?: string | undefined } => ({
    cursor: typeof search["cursor"] === "string" ? search["cursor"] : undefined,
    evento: typeof search["evento"] === "string" ? search["evento"] : undefined,
  }),
  component: Audit,
});
