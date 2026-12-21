import { createContext, useContext } from "react";

export type Confirmation = {
  title: string;
  description: string;
  label: string;
  action: () => void;
  destructive?: boolean;
};

export const ConfirmationContext = createContext<(request: Confirmation) => void>(() => {});

export function useConfirmation() {
  return useContext(ConfirmationContext);
}
