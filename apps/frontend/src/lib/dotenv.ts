export type EnvEntry = { key: string; value: string };

export function parseEnv(text: string): EnvEntry[] {
  const entries = new Map<string, string>();
  const lines = text
    .replace(/^\uFEFF/, "")
    .replace(/\r\n?/g, "\n")
    .split("\n");
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i]!.trim();
    if (!line || line.startsWith("#")) continue;
    const number = i + 1;
    const match = /^(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$/.exec(line);
    if (!match) throw new Error("Use CHAVE=valor na linha " + number + ".");
    const key = match[1]!;
    if (entries.has(key)) throw new Error("Chave repetida na linha " + number + ".");
    let value = match[2]!;
    const quote = value[0];
    if (quote === '"' || quote === "'") {
      let part = value.slice(1);
      let decoded = "";
      let closed = false;
      while (!closed) {
        for (let j = 0; j < part.length; j++) {
          const char = part[j]!;
          if (char === quote) {
            if (!/^\s*(?:#.*)?$/.test(part.slice(j + 1)))
              throw new Error("Confira o texto após as aspas na linha " + (i + 1) + ".");
            closed = true;
            break;
          }
          if (char === "\\" && quote === '"' && j + 1 < part.length) {
            const next = part[++j]!;
            const escapes: Record<string, string> = { n: "\n", r: "\r", '"': '"', "\\": "\\" };
            decoded += escapes[next] ?? "\\" + next;
          } else {
            decoded += char;
          }
        }
        if (!closed) {
          if (++i >= lines.length)
            throw new Error("Feche as aspas do valor iniciado na linha " + number + ".");
          decoded += "\n";
          part = lines[i]!;
        }
      }
      value = decoded;
    } else {
      value = value.split("#", 1)[0]!.trim();
    }
    entries.set(key, value);
  }
  if (!entries.size) throw new Error("O arquivo está vazio ou contém apenas comentários.");
  return Array.from(entries, ([key, value]) => ({ key, value }));
}
