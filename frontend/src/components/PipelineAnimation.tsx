// Animação decorativa da tela de login: pipeline de 4 etapas em loop de 4 segundos.
// Os estilos (classes pipe-*) ficam no final do index.css.

const TOP =
  'M24,60 A16,16 0 0 1 55.199,55 L171.468,55 A16,16 0 0 1 201.866,55 L318.134,55 A16,16 0 0 1 348.532,55 L464.801,55 A16,16 0 0 1 496,60'
const BOTTOM =
  'M24,60 A16,16 0 0 0 55.199,65 L171.468,65 A16,16 0 0 0 201.866,65 L318.134,65 A16,16 0 0 0 348.532,65 L464.801,65 A16,16 0 0 0 496,60'
const OUTLINE =
  'M24,60 A16,16 0 0 1 55.199,55 L171.468,55 A16,16 0 0 1 201.866,55 L318.134,55 A16,16 0 0 1 348.532,55 L464.801,55 A16,16 0 0 1 496,60 A16,16 0 0 1 464.801,65 L348.532,65 A16,16 0 0 1 318.134,65 L201.866,65 A16,16 0 0 1 171.468,65 L55.199,65 A16,16 0 0 1 24,60 Z'

export default function PipelineAnimation() {
  return (
    <div className="pipe mt-10 max-w-[470px] lg:mt-12" aria-hidden="true">
      <svg viewBox="0 30 520 60" role="presentation" className="block h-auto w-full overflow-visible">
        <defs>
          <linearGradient id="pipe-grad" x1="0" y1="0" x2="1" y2="0">
            <stop offset="0" stopColor="#ff6a3d" />
            <stop offset="1" stopColor="#ffb23d" />
          </linearGradient>
        </defs>
        <path className="pipe-base" d={OUTLINE} />
        <path className="pipe-on" pathLength={100} d={TOP} />
        <path className="pipe-on" pathLength={100} d={BOTTOM} />
        <path className="pipe-ck pipe-k1" d="M34.5,60.5l4,4l8,-9" />
        <path className="pipe-ck pipe-k2" d="M181.167,60.5l4,4l8,-9" />
        <path className="pipe-ck pipe-k3" d="M327.833,60.5l4,4l8,-9" />
        <path className="pipe-ck pipe-k4" d="M474.5,60.5l4,4l8,-9" />
      </svg>
      <div className="mt-2.5 flex justify-between px-[4.2%] text-[13px] text-slate-600">
        <span>Pipeline disparada</span>
        <span>Aplicação Online</span>
      </div>
    </div>
  )
}