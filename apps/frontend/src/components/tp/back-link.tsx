import { Link, useCanGoBack, useRouter } from "@tanstack/react-router";
import { ArrowLeft, ChevronRight } from "lucide-react";
import { navigationLabel, pathOf, useNavigationTrail } from "@/hooks/useNavigationTrail";

export function BackLink({ cancel = false }: { cancel?: boolean }) {
  const trail = useNavigationTrail();
  const router = useRouter();
  const canGoBack = useCanGoBack();
  if (!canGoBack && trail.length < 2) return null;

  const steps = trail.map((href, index) => {
    const path = pathOf(href);
    const url = new URL(href, "http://localhost");
    return {
      label: navigationLabel(href),
      link: {
        to: path,
        search: Object.fromEntries(url.searchParams),
        hash: url.hash.slice(1),
        state: { navigationTrail: trail.slice(0, index) },
      },
    };
  });
  const parent = steps[steps.length - 2];
  const backClass =
    "inline-flex size-11 shrink-0 items-center justify-center rounded-md text-muted-foreground hover:bg-muted hover:text-foreground focus-visible:outline-2 focus-visible:outline-ring";
  if (cancel) {
    return canGoBack ? (
      <button
        type="button"
        onClick={() => router.history.back()}
        className="tp-button text-primary hover:bg-primary/10"
      >
        Cancelar
      </button>
    ) : parent ? (
      <Link {...parent.link} className="tp-button text-primary hover:bg-primary/10">
        Cancelar
      </Link>
    ) : null;
  }

  return (
    <div className="flex items-start gap-1.5">
      {canGoBack ? (
        <button
          type="button"
          onClick={() => router.history.back()}
          aria-label="Voltar à tela anterior"
          title="Voltar à tela anterior"
          className={backClass}
        >
          <ArrowLeft size={18} aria-hidden />
        </button>
      ) : (
        parent && (
          <Link
            {...parent.link}
            aria-label={`Voltar para ${parent.label}`}
            title={`Voltar para ${parent.label}`}
            className={backClass}
          >
            <ArrowLeft size={18} aria-hidden />
          </Link>
        )
      )}
      <nav aria-label="Caminho de navegação" className="min-w-0">
        <ol className="flex flex-wrap items-center gap-x-1.5 gap-y-1 text-sm">
          {steps.map(({ label, link }, i) => (
            <li key={trail[i]} className="inline-flex min-h-11 min-w-0 items-center gap-1.5">
              {i > 0 && (
                <ChevronRight size={14} aria-hidden className="shrink-0 text-muted-foreground" />
              )}
              {i === steps.length - 1 ? (
                <span aria-current="page" className="font-medium wrap-anywhere">
                  {label}
                </span>
              ) : (
                <Link
                  {...link}
                  className="inline-flex min-h-11 min-w-0 items-center rounded-sm text-muted-foreground [overflow-wrap:anywhere] hover:text-primary hover:underline focus-visible:outline-ring"
                >
                  {label}
                </Link>
              )}
            </li>
          ))}
        </ol>
      </nav>
    </div>
  );
}
