import { describe, expect, it } from "vitest";
import { parseEnv } from "./dotenv";

describe("Importação .env", () => {
  it("preserva cercas de aspas, quebras de linha e valores literais", () => {
    expect(
      parseEnv(
        "\uFEFF# arquivo\r\nexport API_KEY=\"abc=123#fim\" # nota\r\nEMPTY=\r\nMULTI='linha 1\nlinha 2'\nREF=$HOME",
      ),
    ).toEqual([
      { key: "API_KEY", value: "abc=123#fim" },
      { key: "EMPTY", value: "" },
      { key: "MULTI", value: "linha 1\nlinha 2" },
      { key: "REF", value: "$HOME" },
    ]);
  });
  it.each(["A=ok\nlinha inválida", "A=um\nA=dois", "A='sem fim", "# vazio", 'A="ok"extra'])(
    "rejeita todo o arquivo inválido",
    (source) => {
      expect(() => parseEnv(source)).toThrow();
    },
  );
});
