import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, expect, it, vi } from "vitest";
import { oauth, write } from "@/api/live";
import { AccessLink, Recovery } from "./identity";

vi.mock("@/api/live", async (original) => ({
  ...(await original<typeof import("@/api/live")>()),
  oauth: vi.fn(),
  write: vi.fn(),
}));

vi.mock("./ui", () => ({
  AuthScreen: ({ desc, children }: { desc: string; children: ReactNode }) => (
    <main>
      {desc}
      {children}
    </main>
  ),
  Btn: ({ to, children }: { to: string; children: ReactNode }) => <a href={to}>{children}</a>,
}));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  history.replaceState(null, "", "/");
});

it.each([
  ["GitHub", "github"],
  ["GitLab", "gitlab"],
] as const)("inicia o aceite do convite pelo %s sem solicitar senha", async (name, provider) => {
  history.replaceState(null, "", "/convite#token=convite-teste");
  render(
    <QueryClientProvider client={new QueryClient()}>
      <AccessLink />
    </QueryClientProvider>,
  );
  fireEvent.click(screen.getByRole("button", { name: "Continuar com " + name }));
  expect(oauth).toHaveBeenCalledWith(provider, {
    purpose: "invitation",
    invitationToken: "convite-teste",
  });
  expect(write).not.toHaveBeenCalled();
});

it("orienta a solicitar o link ao administrador sem enviar uma solicitação pública", () => {
  render(<Recovery />);
  expect(screen.getByText(/Peça ao administrador/)).toBeInTheDocument();
  expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
  expect(screen.getByRole("link", { name: "Voltar ao login" })).toHaveAttribute("href", "/");
  expect(write).not.toHaveBeenCalled();
});

it("mantém o convite ao orientar o login em outra aba e confirmar a senha atual", async () => {
  history.replaceState(null, "", "/convite#token=convite-teste");
  render(
    <QueryClientProvider client={new QueryClient()}>
      <AccessLink />
    </QueryClientProvider>,
  );
  expect(location.hash).toBe("");
  expect(screen.getByLabelText("Nova senha")).toHaveAttribute("autocomplete", "new-password");
  fireEvent.click(screen.getByRole("checkbox"));
  expect(screen.getByRole("link", { name: /login em outra aba/ })).toHaveAttribute(
    "target",
    "_blank",
  );
  const input = screen.getByLabelText("Senha atual");
  expect(input).toHaveAttribute("autocomplete", "current-password");
  const password = crypto.randomUUID();
  fireEvent.change(input, { target: { value: password } });
  fireEvent.click(screen.getByRole("button", { name: "Aceitar convite" }));
  expect(await screen.findByText("Ver projetos")).toHaveAttribute("href", "/projetos");
  expect(write).toHaveBeenCalledWith("auth/invitations/accept", {
    token: "convite-teste",
    password,
  });
});
