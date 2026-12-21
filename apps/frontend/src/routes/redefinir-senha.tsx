import { createFileRoute } from "@tanstack/react-router";
import { AccessLink } from "@/components/tp/identity";
export const Route = createFileRoute("/redefinir-senha")({ component: () => <AccessLink reset /> });
