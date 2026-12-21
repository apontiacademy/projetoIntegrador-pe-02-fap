import { useSyncExternalStore } from "react";

export type ThemePreference = "system" | "light" | "dark";
const key = "tp-theme";
const query = "(prefers-color-scheme: dark)";
const eventName = "tp-theme-change";
const accessPaths = [
  "/",
  "/convite",
  "/recuperar",
  "/redefinir-senha",
  "/instrucoes-enviadas",
  "/verificacao",
  "/codigo-recuperacao",
];
let sessionPreference: ThemePreference | undefined;

function readPreference(): ThemePreference {
  if (sessionPreference) return sessionPreference;
  try {
    const stored = localStorage.getItem(key);
    if (stored === "light" || stored === "dark") return stored;
  } catch {
    /* Storage can be unavailable in a private browsing session. */
  }
  return "system";
}

function applyTheme() {
  const path = window.location.pathname.replace(/\/+$/, "") || "/";
  const preference = accessPaths.includes(path) ? "system" : readPreference();
  const dark =
    preference === "dark" || (preference === "system" && window.matchMedia(query).matches);
  document.documentElement.classList.toggle("dark", dark);
}

// Runs in the document head before the first paint, including on the login screen.
export const initialThemeScript = `(() => {
  let preference;
  const path = location.pathname.replace(/\\/+$/, "") || "/";
  if (!${JSON.stringify(accessPaths)}.includes(path)) {
    try { preference = localStorage.getItem("${key}"); } catch {}
  }
  const dark = preference === "dark" || (preference !== "light" && window.matchMedia("${query}").matches);
  document.documentElement.classList.toggle("dark", dark);
})();`;

export function watchSystemTheme() {
  const media = window.matchMedia(query);
  function onStorage(event: StorageEvent) {
    if (event.key !== null && event.key !== key) return;
    sessionPreference = undefined;
    applyTheme();
    window.dispatchEvent(new Event(eventName));
  }
  media.addEventListener("change", applyTheme);
  window.addEventListener("pageshow", applyTheme);
  window.addEventListener("storage", onStorage);
  applyTheme();
  return () => {
    media.removeEventListener("change", applyTheme);
    window.removeEventListener("pageshow", applyTheme);
    window.removeEventListener("storage", onStorage);
  };
}

function subscribe(notify: () => void) {
  window.addEventListener(eventName, notify);
  return () => window.removeEventListener(eventName, notify);
}

export function useThemePreference() {
  return useSyncExternalStore(subscribe, readPreference, (): ThemePreference => "system");
}

export function saveThemePreference(preference: ThemePreference) {
  let persisted = true;
  try {
    localStorage.setItem(key, preference);
    sessionPreference = undefined;
  } catch {
    sessionPreference = preference;
    persisted = false;
  }
  applyTheme();
  window.dispatchEvent(new Event(eventName));
  return persisted;
}
