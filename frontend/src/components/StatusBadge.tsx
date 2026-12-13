import type { ProjectStatus } from '../types'

const STYLES: Record<ProjectStatus, { label: string; className: string }> = {
  NOT_PUBLISHED: { label: 'Não publicado', className: 'bg-slate-100 text-slate-600' },
  QUEUED: { label: 'Em fila', className: 'bg-slate-100 text-slate-700' },
  BUILDING: { label: 'Buildando', className: 'bg-amber-100 text-amber-800' },
  PUBLISHING: { label: 'Publicando', className: 'bg-amber-100 text-amber-800' },
  ONLINE: { label: 'Online', className: 'bg-green-100 text-green-800' },
  COMPLETED: { label: 'Concluído', className: 'bg-slate-100 text-slate-700' },
  ERROR: { label: 'Erro', className: 'bg-red-100 text-red-800' },
}

export default function StatusBadge({ status }: { status: ProjectStatus }) {
  const s = STYLES[status]
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-bold before:h-1.5 before:w-1.5 before:rounded-full before:bg-current before:content-[''] ${s.className}`}
    >
      {s.label}
    </span>
  )
}