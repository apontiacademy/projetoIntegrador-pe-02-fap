import type { EnvEntry } from "./dotenv";

export const healthPathPattern = "/(?:[a-zA-Z0-9_\\-]+/)*[a-zA-Z0-9_\\-]*";
export const workflowFilePattern = "[a-zA-Z0-9][a-zA-Z0-9._\\-]{0,95}\\.ya?ml";
export const envKeyPattern = "[A-Z_][A-Z0-9_]{0,63}";
export const envValueLimit = 8192;
export const envLimit = 40;

export function validateEnvChanges(changes: EnvEntry[], existingKeys: string[]) {
  const keys = new Set(existingKeys);
  for (const { key, value } of changes) {
    if (!new RegExp("^" + envKeyPattern + "$").test(key)) {
      throw new Error(
        `A chave "${key}" deve ter até 64 caracteres e usar letras maiúsculas, números ou sublinhado. Comece por letra ou sublinhado.`,
      );
    }
    if (value.length > envValueLimit || /[\r\n]/u.test(value) || value.includes("\0")) {
      throw new Error(
        `O valor de "${key}" deve ter até 8192 caracteres, sem quebras de linha nem caracteres nulos.`,
      );
    }
    keys.add(key);
  }
  if (keys.size > envLimit) throw new Error("O projeto aceita até 40 variáveis.");
}
