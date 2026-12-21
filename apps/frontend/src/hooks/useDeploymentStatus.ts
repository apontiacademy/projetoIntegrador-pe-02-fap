import { useEffect } from "react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { read, type Op } from "@/api/live";

export function operationPending(op?: Op | null) {
  return op?.status === "QUEUED" || op?.status === "RUNNING" || op?.status === "RECONCILING";
}

export function useDeploymentStatus(projectPath: string, statusUrl?: string) {
  const cache = useQueryClient();
  const query = useQuery({
    queryKey: ["private", "deployment-status", statusUrl],
    queryFn: ({ signal }) => read<Op>(statusUrl!, signal),
    enabled: Boolean(statusUrl),
    refetchInterval: ({ state }) => (!state.data || operationPending(state.data) ? 3000 : false),
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    retry: false,
  });
  const terminalId = query.data && !operationPending(query.data) ? query.data.id : undefined;

  useEffect(() => {
    if (!terminalId) return;
    void cache.invalidateQueries({ queryKey: ["private", projectPath], exact: true });
    void cache.invalidateQueries({
      predicate: ({ queryKey }) =>
        queryKey[0] === "private" &&
        (queryKey[1] === `${projectPath}/deployments` ||
          (typeof queryKey[1] === "string" &&
            queryKey[1].startsWith(`${projectPath}/deployments?`))),
    });
  }, [cache, projectPath, terminalId]);

  return query;
}
