import type { LinkProps } from "@tanstack/react-router";
type To = NonNullable<LinkProps["to"]>;

export const nav: [string, To, string][] = [
  ["Projetos", "/projetos", "/projet"],
  ["Repositórios", "/repositorios", "/repositorios"],
  ["Equipe", "/equipe", "/equipe"],
  ["Auditoria", "/auditoria", "/auditoria"],
];
