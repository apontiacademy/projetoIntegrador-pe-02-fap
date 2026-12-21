import { usePanel } from "@/api/live";
import { useSyncExternalStore } from "react";
function subscribe(update: () => void) {
  window.addEventListener("tp-profile", update);
  return () => window.removeEventListener("tp-profile", update);
}
export function useProfileName() {
  const { me } = usePanel();
  const fallback = me.user.displayName?.trim() || me.user.email.split("@")[0] || me.user.email;
  return useSyncExternalStore(
    subscribe,
    () => {
      try {
        return sessionStorage.getItem("display-" + me.user.id) || fallback;
      } catch {
        return fallback;
      }
    },
    () => fallback,
  );
}
export function saveProfileName(name: string, id: string) {
  sessionStorage.setItem("display-" + id, name);
  window.dispatchEvent(new Event("tp-profile"));
}
