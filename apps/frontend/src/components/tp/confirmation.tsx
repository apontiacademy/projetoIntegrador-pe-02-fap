import { ConfirmationContext, type Confirmation } from "@/hooks/useConfirmation";
import { useState, type ReactNode } from "react";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";

export function ConfirmationProvider({ children }: { children: ReactNode }) {
  const [request, setRequest] = useState<Confirmation | null>(null);
  return (
    <ConfirmationContext.Provider value={setRequest}>
      {children}
      <AlertDialog open={!!request} onOpenChange={(open) => !open && setRequest(null)}>
        <AlertDialogContent className="w-[calc(100%-2rem)] max-w-md rounded-xl border-border">
          <AlertDialogTitle>{request?.title}</AlertDialogTitle>
          <AlertDialogDescription className="wrap-anywhere">
            {request?.description}
          </AlertDialogDescription>
          <AlertDialogFooter>
            <AlertDialogCancel>Cancelar</AlertDialogCancel>
            <AlertDialogAction
              className={
                request?.destructive
                  ? "bg-destructive text-white hover:bg-destructive/90"
                  : undefined
              }
              onClick={() => request?.action()}
            >
              {request?.label}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </ConfirmationContext.Provider>
  );
}
