import { useRef, useState, type Dispatch, type SetStateAction } from "react";
import { FileUp } from "lucide-react";
import { Card } from "./ui";
import { parseEnv, type EnvEntry } from "@/lib/dotenv";
import { envKeyPattern, envLimit, envValueLimit, validateEnvChanges } from "@/lib/project-fields";

const secondary = "tp-button border border-border bg-card hover:bg-muted";
const input = "tp-field mt-1 block";

export function EnvEditor({
  entries,
  setEntries,
}: {
  entries: EnvEntry[];
  setEntries: Dispatch<SetStateAction<EnvEntry[]>>;
}) {
  const fileInput = useRef<HTMLInputElement>(null);
  const [key, setKey] = useState("");
  const [value, setValue] = useState("");
  const [editing, setEditing] = useState(false);
  const [removing, setRemoving] = useState("");
  const [pending, setPending] = useState<EnvEntry[]>([]);
  const [reading, setReading] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const conflicts = pending.filter((item) =>
    entries.some((entry) => entry.key === item.key),
  ).length;

  function clearEditor() {
    setEditing(false);
    setKey("");
    setValue("");
  }
  async function readFile(file: File) {
    setError("");
    setNotice("");
    setPending([]);
    setReading(true);
    try {
      if (file.size > 1024 * 1024) throw Error("Selecione um arquivo de até 1 MB.");
      const changes = parseEnv(await file.text());
      validateEnvChanges(
        changes,
        entries.map((entry) => entry.key),
      );
      setPending(changes);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Não foi possível ler o arquivo.");
    } finally {
      setReading(false);
    }
  }
  function apply(changes: EnvEntry[]) {
    try {
      validateEnvChanges(
        changes,
        entries.map((entry) => entry.key),
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : "Confira as variáveis informadas.");
      return false;
    }
    setEntries((previous) => {
      const merged = new Map(previous.map((entry) => [entry.key, entry]));
      changes.forEach((entry) => merged.set(entry.key, entry));
      return Array.from(merged.values());
    });
    return true;
  }

  return (
    <>
      <Card title="Importação de arquivo">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <p className="text-sm text-muted-foreground">
            Selecione um arquivo .env e revise as chaves antes de importar.
          </p>
          <input
            ref={fileInput}
            type="file"
            hidden
            onChange={(event) => {
              const file = event.target.files?.[0];
              event.target.value = "";
              if (file) void readFile(file);
            }}
          />
          <button
            type="button"
            disabled={reading}
            className={secondary}
            onClick={() => fileInput.current?.click()}
          >
            <FileUp className="mr-2 inline" size={16} aria-hidden />
            {reading ? "Lendo arquivo…" : "Importar .env"}
          </button>
        </div>
        {pending.length > 0 && (
          <div className="space-y-3 rounded-md border border-border p-3">
            <h3 className="text-sm font-medium">Revisar importação ({pending.length})</h3>
            <ul className="flex max-h-40 flex-wrap gap-2 overflow-auto">
              {pending.map((entry) => (
                <li
                  key={entry.key}
                  className="break-all rounded bg-muted px-2 py-1 font-mono text-xs"
                >
                  {entry.key}
                </li>
              ))}
            </ul>
            {conflicts > 0 && (
              <p className="text-sm">Valores existentes que serão substituídos: {conflicts}.</p>
            )}
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                className="tp-button bg-primary text-primary-foreground hover:bg-primary/90"
                onClick={() => {
                  if (!apply(pending)) return;
                  setPending([]);
                  clearEditor();
                  setNotice("Importação concluída.");
                  setError("");
                }}
              >
                Confirmar importação
              </button>
              <button type="button" className={secondary} onClick={() => setPending([])}>
                Cancelar importação
              </button>
            </div>
          </div>
        )}
      </Card>
      <Card title="Variáveis configuradas">
        {entries.length === 0 ? (
          <p className="text-sm text-muted-foreground">Nenhuma variável configurada.</p>
        ) : (
          <ul className="divide-y divide-border">
            {entries.map((entry) => (
              <li key={entry.key} className="flex flex-wrap items-center gap-3 py-2 text-sm">
                <code className="min-w-0 flex-1 break-all">{entry.key}</code>
                <span aria-label="Valor oculto">••••••••</span>
                <button
                  type="button"
                  aria-label={"Editar " + entry.key}
                  className="tp-text-action text-primary"
                  onClick={() => {
                    setEditing(true);
                    setKey(entry.key);
                    setValue("");
                    setError("");
                    setRemoving("");
                  }}
                >
                  Editar
                </button>
                {removing === entry.key ? (
                  <>
                    <button
                      type="button"
                      className="tp-text-action text-destructive"
                      onClick={() => {
                        setEntries((previous) => previous.filter((item) => item.key !== entry.key));
                        if (key === entry.key) clearEditor();
                        setRemoving("");
                        setNotice("Variável removida.");
                      }}
                    >
                      Confirmar remoção
                    </button>
                    <button
                      type="button"
                      className="tp-text-action"
                      onClick={() => setRemoving("")}
                    >
                      Cancelar
                    </button>
                  </>
                ) : (
                  <button
                    type="button"
                    className="tp-text-action text-destructive"
                    aria-label={"Remover " + entry.key}
                    onClick={() => setRemoving(entry.key)}
                  >
                    Remover
                  </button>
                )}
              </li>
            ))}
          </ul>
        )}
        <form
          className="max-w-2xl space-y-3 border-t border-border pt-3"
          onSubmit={(event) => {
            event.preventDefault();
            const name = key.trim();
            if (!editing && entries.some((entry) => entry.key === name)) {
              setError("Essa chave já existe. Selecione Editar para alterar seu valor.");
              return;
            }
            if (!apply([{ key: name, value }])) return;
            clearEditor();
            setError("");
            setNotice("Variável salva.");
          }}
        >
          <div className="grid gap-3 sm:grid-cols-2">
            <label className="text-sm font-medium">
              Chave
              <input
                required
                readOnly={editing}
                maxLength={64}
                pattern={envKeyPattern}
                title="Use letras maiúsculas, números e sublinhado, começando por letra ou sublinhado."
                placeholder="APP_ENV"
                value={key}
                onChange={(e) => setKey(e.target.value)}
                className={input}
              />
            </label>
            <label className="text-sm font-medium">
              {editing ? "Novo valor" : "Valor"}
              <input
                type="password"
                maxLength={envValueLimit}
                autoComplete="off"
                value={value}
                onChange={(e) => setValue(e.target.value)}
                className={input}
              />
            </label>
          </div>
          <p className="text-xs text-muted-foreground">
            {entries.length} de {envLimit} variáveis. Use chaves em maiúsculas e valores sem quebras
            de linha.
          </p>
          <button type="submit" className={secondary}>
            {editing ? "Salvar alteração" : "Adicionar variável"}
          </button>
          {editing && (
            <button type="button" className="tp-text-action ml-2" onClick={clearEditor}>
              Cancelar edição
            </button>
          )}
        </form>
      </Card>
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
      <p role="status" className="text-sm text-muted-foreground empty:hidden">
        {notice}
      </p>
    </>
  );
}
