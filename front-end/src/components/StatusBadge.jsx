export default function StatusBadge({ status }) {
  const styles = {
    Online: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    Parada: 'bg-slate-100 text-slate-700 border-slate-300',
    'Concluído': 'bg-emerald-50 text-emerald-700 border-emerald-200',
    'Em fila': 'bg-amber-50 text-amber-700 border-amber-200',
    Buildando: 'bg-blue-50 text-blue-700 border-blue-200',
    Publicando: 'bg-indigo-50 text-indigo-700 border-indigo-200',
    'Em andamento': 'bg-blue-50 text-blue-700 border-blue-200',
    Cancelado: 'bg-gray-100 text-gray-600 border-gray-200',
    Erro: 'bg-red-50 text-red-700 border-red-200',
    'Não publicado': 'bg-gray-100 text-gray-600 border-gray-200',
  };

  const dotColors = {
    Online: 'bg-emerald-500',
    Parada: 'bg-slate-500',
    'Concluído': 'bg-emerald-500',
    'Em fila': 'bg-amber-500 animate-pulse',
    Buildando: 'bg-blue-600 animate-pulse',
    Publicando: 'bg-indigo-600 animate-pulse',
    'Em andamento': 'bg-blue-600 animate-pulse',
    Cancelado: 'bg-gray-400',
    Erro: 'bg-red-500',
    'Não publicado': 'bg-gray-400',
  };

  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-semibold ${
        styles[status] || styles['Não publicado']
      }`}
    >
      <span className={`h-1.5 w-1.5 rounded-full ${dotColors[status] || 'bg-gray-400'}`} />
      {status}
    </span>
  );
}