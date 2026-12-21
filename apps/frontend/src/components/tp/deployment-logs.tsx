import { useState } from "react";
import { Copy, RefreshCw, SquareTerminal } from "lucide-react";
import { ApiError } from "@/api/http-client";
import { message, secondary, useResource } from "@/api/live";
import type { paths } from "@/api/schema";
import { Card, LoadingRows } from "./ui";

type Logs = paths["/projects/{id}/logs"]["get"]["responses"][200]["content"]["application/json"];

export function DeploymentLogs({ path, activeId }: { path: string; activeId: string | undefined }) {
  const [tail, setTail] = useState("100");
  const [copyNotice, setCopyNotice] = useState("");
  const logs = useResource<Logs>(`${path}/logs?tail=${tail}`, true, 0, activeId ?? "inactive");
  const output = !logs.error && logs.data?.runtime === "ACTIVE" ? logs.data.text : "";
  const denied = logs.error instanceof ApiError && logs.error.status === 403;

  async function copy() {
    try {
      await navigator.clipboard.writeText(output);
      setCopyNotice("Logs copiados.");
    } catch {
      setCopyNotice("Não foi possível copiar os logs.");
    }
  }

  return (
    <Card title="Logs da versão ativa">
      <div className="flex flex-col gap-2 sm:flex-row sm:flex-wrap sm:items-center">
        <label className="flex items-center gap-3 sm:mr-auto">
          Linhas
          <select
            className="tp-field sm:max-w-28"
            value={tail}
            onChange={(e) => {
              setCopyNotice("");
              setTail(e.target.value);
            }}
          >
            <option value="100">100</option>
            <option value="200">200</option>
            <option value="500">500</option>
          </select>
        </label>
        <button
          type="button"
          className={secondary + " gap-2"}
          disabled={logs.isFetching || denied}
          onClick={() => {
            setCopyNotice("");
            void logs.refetch();
          }}
        >
          <RefreshCw
            aria-hidden
            className={`size-4 shrink-0 ${logs.isFetching ? "motion-safe:animate-spin" : ""}`}
          />
          {logs.isFetching ? "Consultando…" : "Atualizar logs"}
        </button>
        <button
          type="button"
          className={secondary + " gap-2"}
          disabled={!output || logs.isFetching}
          onClick={() => void copy()}
        >
          <Copy aria-hidden className="size-4 shrink-0" />
          Copiar logs
        </button>
      </div>
      {copyNotice && (
        <p role="status" className="text-sm">
          {copyNotice}
        </p>
      )}
      {logs.isPending && <LoadingRows label="Carregando logs" />}
      {logs.error && (
        <p role="alert" className="text-sm text-status-indicator-bad">
          {denied
            ? "Você não tem permissão para consultar os logs deste projeto."
            : message(logs.error)}
        </p>
      )}
      {!logs.error && logs.data && (
        <>
          {logs.data.runtime === "INACTIVE" ? (
            <p>
              {activeId
                ? "O contêiner da versão publicada está parado."
                : "Nenhuma versão publicada neste projeto."}
            </p>
          ) : output ? (
            <div className="overflow-hidden rounded-md border border-panel-line bg-panel text-panel-foreground">
              <div className="flex items-center gap-2 border-b border-panel-line bg-panel-raised px-3 py-2 text-xs">
                <SquareTerminal aria-hidden className="size-4 shrink-0 text-panel-accent" />
                Saída do contêiner
              </div>
              <pre
                tabIndex={0}
                role="region"
                aria-label="Saída do contêiner"
                className="max-h-[60vh] overflow-auto py-2 text-sm leading-6 whitespace-pre-wrap wrap-anywhere focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-panel-accent"
              >
                {output.split(/(?<=\n)/).map((line, index) => (
                  <span
                    key={index}
                    data-line={index + 1}
                    className="grid grid-cols-[3rem_minmax(0,1fr)] gap-3 pr-3 hover:bg-panel-raised before:border-r before:border-panel-line before:pr-2 before:text-right before:text-xs before:leading-6 before:tabular-nums before:text-panel-muted before:select-none before:content-[attr(data-line)]"
                  >
                    {line}
                  </span>
                ))}
              </pre>
            </div>
          ) : (
            <p>Nenhuma linha disponível.</p>
          )}
          {logs.data.truncated && (
            <p role="status" className="text-sm text-muted-foreground">
              A saída foi limitada. A cópia inclui apenas o texto exibido.
            </p>
          )}
        </>
      )}
    </Card>
  );
}
