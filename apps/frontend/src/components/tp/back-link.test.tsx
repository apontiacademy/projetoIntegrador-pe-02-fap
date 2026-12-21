import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { ReactNode } from "react";
import { BackLink } from "./back-link";

const history = vi.hoisted(() => ({ back: vi.fn(), available: true }));
const location = vi.hoisted(() => ({ href: "", state: { navigationTrail: [] as string[] } }));
vi.mock("@tanstack/react-router", () => ({
  useCanGoBack: () => history.available,
  useRouter: () => ({ history }),
  useLocation: () => location,
  Link: ({ to, children }: { to: string; children: ReactNode }) => <a href={to}>{children}</a>,
}));
afterEach(cleanup);
beforeEach(() => {
  location.href = "/auditoria?evento=registro";
  location.state.navigationTrail = [];
  history.available = true;
  history.back.mockClear();
});

it("usa o histórico mesmo quando há uma página pai na trilha", () => {
  history.available = true;
  render(<BackLink />);
  fireEvent.click(screen.getByRole("button", { name: "Voltar à tela anterior" }));
  expect(history.back).toHaveBeenCalledOnce();
});

it("oferece a lista de auditoria ao abrir um log diretamente", () => {
  history.available = false;
  render(<BackLink />);
  expect(screen.getByRole("link", { name: "Auditoria" })).toHaveAttribute("href", "/auditoria");
  expect(screen.getByText("Log da alteração")).toHaveAttribute("aria-current", "page");
});

it.each([
  ["/administracao", "/equipe/convites", "Administração", "Convites"],
  ["/administracao", "/equipe/aprovacoes", "Administração", "Solicitações de acesso"],
  ["/repositorios", "/equipe/aprovacoes", "Repositórios", "Solicitações de acesso"],
])("preserva a origem %s ao abrir %s", (origin, target, originLabel, targetLabel) => {
  location.href = target;
  location.state.navigationTrail = [origin];
  render(<BackLink />);
  expect(screen.getByRole("link", { name: originLabel })).toHaveAttribute("href", origin);
  expect(screen.getByText(targetLabel)).toHaveAttribute("aria-current", "page");
});
