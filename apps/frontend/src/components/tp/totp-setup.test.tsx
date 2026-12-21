import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { TotpSetup } from "./totp-setup";

afterEach(cleanup);

describe("TotpSetup", () => {
  it("gera o QR no painel e oferece a chave manual da mesma configuração", () => {
    const seed = "JBSWY3DPEHPK3PXP";
    const uri = `otpauth://totp/Teraploy:demo?secret=${seed}&issuer=Teraploy&period=30`;
    render(<TotpSetup uri={uri} />);
    const qr = screen.getByRole("img", { name: /QR code para cadastrar/ });
    expect(qr.querySelector("path")).not.toBeNull();
    expect(qr.querySelector("image")).toBeNull();
    expect(screen.getByText(seed)).toBeInTheDocument();
  });
});
