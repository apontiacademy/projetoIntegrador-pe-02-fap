import { useLocation } from "@tanstack/react-router";

declare module "@tanstack/react-router" {
  interface HistoryState {
    navigationTrail?: string[];
  }
}

const pages: Record<string, [string, string?]> = {
  "/": ["Login"],
  "/verificacao": ["Verificação", "/"],
  "/codigo-recuperacao": ["Código de recuperação", "/verificacao"],
  "/redefinir-senha": ["Redefinir senha", "/recuperar"],
  "/recuperar": ["Recuperar acesso", "/"],
  "/instrucoes-enviadas": ["Instruções enviadas", "/recuperar"],
  "/convite": ["Aceitar convite"],
  "/navegacao": ["Menu"],
  "/conta": ["Conta"],
  "/conta/mfa": ["Configurar 2FA", "/conta"],
  "/conta/codigos": ["Códigos de recuperação", "/conta/mfa"],
  "/conta/vinculada": ["Contas vinculadas", "/conta"],
  "/equipe": ["Equipe"],
  "/equipe/convidar": ["Convidar integrante", "/equipe"],
  "/equipe/convites": ["Convites", "/equipe"],
  "/equipe/aprovacoes": ["Solicitações de acesso", "/equipe"],
  "/equipe/permissoes": ["Permissões", "/equipe"],
  "/repositorios": ["Repositórios"],
  "/repositorios/solicitar": ["Solicitar habilitação", "/repositorios"],
  "/repositorios/reconectar": ["Reconectar GitHub", "/repositorios"],
  "/administracao": ["Administração"],
  "/auditoria": ["Auditoria"],
  "/auditoria?evento": ["Log da alteração", "/auditoria"],
  "/projetos": ["Projetos"],
  "/projetos/novo": ["Novo projeto", "/projetos"],
  "/projetos/variaveis-iniciais": ["Variáveis de ambiente", "/projetos/novo"],
  "/projetos/viewer": ["Projetos"],
  "/projetos/vazio": ["Projetos"],
  "/projeto": ["Projeto", "/projetos"],
  "/projeto/configuracoes": ["Configurações", "/projeto"],
  "/projeto/excluir": ["Excluir projeto", "/projeto/configuracoes"],
  "/projeto/historico": ["Histórico", "/projeto"],
  "/projeto/restaurar": ["Restaurar versão", "/projeto/historico"],
  "/projeto/variaveis": ["Variáveis", "/projeto"],
  "/projeto/remover-variavel": ["Remover variável", "/projeto/variaveis"],
  "/projeto/confirmar-deploy": ["Confirmar deploy", "/projeto"],
  "/projeto/deploy": ["Publicação em andamento", "/projeto"],
  "/projeto/deploy-falha": ["Falha na publicação", "/projeto"],
  "/projeto/logs": ["Logs", "/projeto"],
};

export function pathOf(href: string) {
  return href.split(/[?#]/, 1)[0]?.replace(/\/$/, "") || "/";
}

const alternateParents: Record<string, string[]> = {
  "/auditoria": ["/administracao"],
  "/equipe": ["/administracao"],
  "/equipe/convidar": ["/administracao", "/equipe/convites"],
  "/equipe/convites": ["/administracao"],
  "/equipe/aprovacoes": ["/administracao", "/repositorios"],
  "/projetos/novo": ["/repositorios", "/projetos/vazio"],
  "/projeto/logs": ["/projeto/deploy-falha"],
  "/projeto/confirmar-deploy": ["/projeto/deploy-falha"],
  "/repositorios": ["/conta/vinculada"],
};

function pageKey(href: string) {
  const path = pathOf(href);
  if (path.startsWith("/projetos/atividade/")) return "/projeto";
  return path === "/auditoria" && new URL(href, "http://localhost").searchParams.has("evento")
    ? "/auditoria?evento"
    : path;
}

export function useNavigationTrail() {
  const { href, state } = useLocation();
  const path = pageKey(href);
  const origin = (state.navigationTrail ?? []).filter(
    (item) => typeof item === "string" && Object.hasOwn(pages, pageKey(item)),
  );
  // Returning to an ancestor (including the wizard) keeps its own context.
  const existing = origin.findIndex((item) => pageKey(item) === path);
  if (existing >= 0) return [...origin.slice(0, existing), href];

  const previous = origin.at(-1);
  if (
    previous &&
    (path === "/navegacao" ||
      path === "/conta" ||
      alternateParents[path]?.includes(pathOf(previous)))
  )
    return [...origin, href];

  const trail = [href];
  let parent = pages[path]?.[1];
  while (parent) {
    const index = origin.findIndex((item) => pageKey(item) === parent);
    if (index >= 0) return [...origin.slice(0, index + 1), ...trail];
    trail.unshift(parent);
    parent = pages[parent]?.[1];
  }
  return trail;
}

export function navigationLabel(href: string) {
  return pages[pageKey(href)]?.[0] ?? "Projeto";
}
