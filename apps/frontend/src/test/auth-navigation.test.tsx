import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import {
  RouterProvider,
  createMemoryHistory,
  createRootRoute,
  createRoute,
  createRouter,
} from "@tanstack/react-router";
import { afterEach, expect, it } from "vitest";
import { Recovery } from "@/components/tp/identity";
import { AuthScreen, Btn } from "@/components/tp/ui";

afterEach(cleanup);

it("volta da recuperação ao login sem uma trilha sobre o banner", async () => {
  const root = createRootRoute();
  const login = createRoute({
    getParentRoute: () => root,
    path: "/",
    component: () => (
      <AuthScreen heading="Acessar minha conta" desc="">
        <Btn to="/recuperar">Esqueci minha senha</Btn>
      </AuthScreen>
    ),
  });
  const recovery = createRoute({
    getParentRoute: () => root,
    path: "/recuperar",
    component: Recovery,
  });
  const router = createRouter({
    routeTree: root.addChildren([login, recovery]),
    history: createMemoryHistory({ initialEntries: ["/"] }),
  });
  render(<RouterProvider router={router} />);

  fireEvent.click(await screen.findByRole("link", { name: "Esqueci minha senha" }));
  expect(await screen.findByRole("heading", { name: "Recuperar acesso" })).toBeInTheDocument();
  expect(
    screen.queryByRole("navigation", { name: "Caminho de navegação" }),
  ).not.toBeInTheDocument();

  fireEvent.click(screen.getByRole("link", { name: "Voltar ao login" }));
  expect(await screen.findByRole("heading", { name: "Acessar minha conta" })).toBeInTheDocument();
  expect(
    screen.queryByRole("navigation", { name: "Caminho de navegação" }),
  ).not.toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Voltar à tela anterior" })).not.toBeInTheDocument();
});
