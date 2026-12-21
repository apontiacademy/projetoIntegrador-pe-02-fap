import { describe, expect, it } from "vitest";
import { parseEnv } from "./dotenv";
import {
  envValueLimit,
  healthPathPattern,
  validateEnvChanges,
  workflowFilePattern,
} from "./project-fields";

describe("Validação de campos de projeto", () => {
  it("rejeita chaves e valores que a API recusaria após importar .env", () => {
    expect(() => validateEnvChanges(parseEnv("minha_chave=valor"), [])).toThrow("maiúsculas");
    expect(() => validateEnvChanges(parseEnv("MULTI='linha 1\nlinha 2'"), [])).toThrow(
      "sem quebras de linha",
    );
    expect(() =>
      validateEnvChanges([{ key: "SECRET", value: "a".repeat(envValueLimit + 1) }], []),
    ).toThrow("8192");
  });

  it("conta apenas chaves novas no limite e permite valores vazios", () => {
    const existing = Array.from({ length: 40 }, (_, i) => "VAR_" + i);
    expect(() => validateEnvChanges([{ key: "VAR_0", value: "" }], existing)).not.toThrow();
    expect(() => validateEnvChanges([{ key: "NEW", value: "" }], existing)).toThrow("40");
  });

  it("aceita o caminho de prontidão e o nome de workflow", () => {
    const health = new RegExp("^" + healthPathPattern + "$", "v");
    const workflow = new RegExp("^" + workflowFilePattern + "$", "v");
    expect(health.test("/api/health-check")).toBe(true);
    expect(health.test("https://host/health")).toBe(false);
    expect(workflow.test("deploy-web.yaml")).toBe(true);
    expect(workflow.test(".github/workflows/deploy.yml")).toBe(false);
  });
});
