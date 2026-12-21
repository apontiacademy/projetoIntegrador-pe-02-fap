import { useSyncExternalStore } from "react";

export const fonts = [
  {
    id: "mono",
    label: "JetBrains Mono (padrão)",
    family: '"JetBrains Mono", ui-monospace, monospace',
  },
  { id: "inter", label: "Inter", family: "Inter, system-ui, sans-serif" },
  { id: "system", label: "Fonte do sistema", family: "system-ui, sans-serif" },
] as const;
export const sizes = [100, 112.5, 125, 150] as const;

export type FontId = (typeof fonts)[number]["id"];
export type TextSize = (typeof sizes)[number];
export type Typography = { font: FontId; size: TextSize };

const defaults: Typography = { font: "mono", size: 100 };
const storageKey = "tp-typography";
const eventName = "tp-typography-change";

// Shared by the pre-paint script and the storage listener. Keep it self-contained.
function applyTypography(
  raw: string | null,
  families: readonly string[],
  scales: readonly number[],
) {
  const [font, size] = (raw ?? "").split(":");
  const index = families.indexOf(font ?? "");
  const root = document.documentElement;
  root.dataset["uiFont"] = index >= 0 ? families[index]! : families[0]!;
  root.dataset["uiScale"] = String(scales.includes(Number(size)) ? Number(size) : scales[0]);
}

const fontIds = fonts.map((font) => font.id);
function refreshFromStorage() {
  try {
    applyTypography(localStorage.getItem(storageKey), fontIds, sizes);
  } catch {
    /* Keep the current session preference. */
  }
}

export const initialTypographyScript = `try { (${applyTypography.toString()})(localStorage.getItem("${storageKey}"), ${JSON.stringify(fontIds)}, ${JSON.stringify(sizes)}) } catch {}`;

export function watchTypography() {
  function onStorage(event: StorageEvent) {
    if (event.key !== storageKey && event.key !== null) return;
    refreshFromStorage();
    window.dispatchEvent(new Event(eventName));
  }
  window.addEventListener("storage", onStorage);
  refreshFromStorage();
  return () => window.removeEventListener("storage", onStorage);
}

function subscribe(notify: () => void) {
  window.addEventListener(eventName, notify);
  return () => window.removeEventListener(eventName, notify);
}
function snapshot() {
  const { uiFont, uiScale } = document.documentElement.dataset;
  return (uiFont ?? defaults.font) + ":" + (uiScale ?? defaults.size);
}
export function useTypography(): Typography {
  const saved = useSyncExternalStore(subscribe, snapshot, () => "mono:100");
  const [font, size] = saved.split(":");
  return {
    font: fonts.find((item) => item.id === font)?.id ?? defaults.font,
    size: sizes.find((item) => item === Number(size)) ?? defaults.size,
  };
}

export function saveTypography({ font, size }: Typography) {
  const raw = font + ":" + size;
  applyTypography(raw, fontIds, sizes);
  window.dispatchEvent(new Event(eventName));
  try {
    localStorage.setItem(storageKey, raw);
    return true;
  } catch {
    return false;
  }
}
