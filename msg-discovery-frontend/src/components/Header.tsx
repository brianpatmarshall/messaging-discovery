import { useQuery } from '@tanstack/react-query'
import { Radio, Database, Layers, Boxes } from 'lucide-react'
import { getHealth, getStats } from '../services/api'
import ThemeSwitcher from './ThemeSwitcher'

/**
 * Top bar: identity on the left, live vitals on the right.
 *
 * The health poll is what tells you Neo4J has gone away. Without it an empty dashboard
 * is ambiguous - nothing scanned yet, or the database is unreachable? - and those need
 * very different responses from the user.
 */
export default function Header() {
  const { data: health, isError } = useQuery({
    queryKey: ['health'],
    queryFn: getHealth,
    refetchInterval: 20_000,
  })

  const { data: stats } = useQuery({ queryKey: ['stats'], queryFn: getStats })

  const connected = health?.status === 'healthy' && !isError

  return (
    <header className="shrink-0 border-b border-deep-edge bg-deep-base/80 backdrop-blur">
      <div className="flex items-center justify-between px-6 py-3 gap-6">
        <div className="flex items-center gap-3 min-w-0">
          <div className="relative shrink-0">
            <Radio className="w-6 h-6 text-signal" />
            {/* A quiet pulse behind the antenna: the app is listening. */}
            <span className="absolute inset-0 rounded-full bg-signal/25 blur-md animate-pulse-slow" />
          </div>
          <div className="min-w-0">
            <h1 className="font-display font-bold text-lg tracking-tight text-ink-bright leading-none">
              MESSAGING<span className="text-signal">/</span>DISCOVERY
            </h1>
            <p className="text-[11px] text-ink-dim tracking-wide mt-0.5">
              Who talks to which broker — and what is hiding it
            </p>
          </div>
        </div>

        <div className="flex items-center gap-5 shrink-0">
          <Vital icon={Boxes} label="systems" value={stats?.systemCount} />
          <Vital icon={Layers} label="wrappers" value={stats?.wrapperCount} />
          <Vital icon={Database} label="files" value={stats?.fileCount} />

          <div className="flex items-center gap-2 pl-5 border-l border-deep-edge">
            <span className={`dot ${connected ? 'dot-live' : 'dot-down'}`} />
            <span className="text-xs font-mono text-ink-dim">
              {connected ? 'NEO4J LINKED' : 'NEO4J DOWN'}
            </span>
          </div>

          <ThemeSwitcher />
        </div>
      </div>
    </header>
  )
}

function Vital({
  icon: Icon,
  label,
  value,
}: {
  icon: React.ElementType
  label: string
  value?: number
}) {
  return (
    <div className="flex items-center gap-2">
      <Icon className="w-4 h-4 text-ink-faint" />
      <span className="font-mono text-sm text-ink-bright tabular-nums">
        {value?.toLocaleString() ?? '—'}
      </span>
      <span className="text-[11px] text-ink-faint uppercase tracking-wider">{label}</span>
    </div>
  )
}
