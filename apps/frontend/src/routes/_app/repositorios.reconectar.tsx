import { createFileRoute } from "@tanstack/react-router";
import { GithubAccount } from "@/components/tp/identity";
export const Route = createFileRoute("/_app/repositorios/reconectar")({ component: GithubAccount });
