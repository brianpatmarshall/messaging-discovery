import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import {
  AlertTriangle, Boxes, FileCode2, Flame, Layers, MapPin, Radar, Send, Fingerprint,
} from 'lucide-react'
import clsx from 'clsx'
import { getStats } from '../services/api'
import { palette, paletteForName } from '../theme/systemColors'
import type { StatsResponse, SystemStat } from '../types'

/**
 * The estate at a glance.
 *
 * <p>Ordered as the questions arrive: what have we got, where is it entangled, what is
 * hiding it, and how do we know. The per-system cards lead because "which brokers are we
 * actually on?" is the question that brings people here in the first place.
 */
export default function Dashboard() {
  const { data: stats, isLoading, isError } = useQuery({ queryKey: ['stats'], queryFn: getStats })

  if (isLoading) return <Loading />
  if (isError || !stats) return <Unavailable />
  if (stats.fileCount === 0) return <Empty />

  return (
    <div className="space-y-6 animate-rise-in">
      <PageHeading
        title="Estate Overview"
        subtitle="Every messaging system found, who stands it up, and who depends on it"
      />

      <div className="grid grid-cols-2 lg:grid-cols-5 gap-3">
        <Tile icon={Boxes} label="Systems in use" value={stats.systemCount} accent="text-signal" />
        <Tile icon={FileCode2} label="Files involved" value={stats.fileCount} accent="text-sys-sky" />
        <Tile icon={Layers} label="In-house wrappers" value={stats.wrapperCount} accent="text-sys-lime" />
        <Tile icon={Send} label="Queues & topics" value={stats.destinationCount} accent="text-sys-amber" />
        <Tile icon={Fingerprint} label="Observations" value={stats.evidenceCount} accent="text-ink-dim" />
      </div>

      <section className="space-y-3">
        <SectionHeading icon={Radar} title="Messaging Systems" />
        <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-3">
          {stats.systems.map((system) => (
            <SystemCard key={system.system} system={system} />
          ))}
        </div>
      </section>

      <div className="grid grid-cols-1 xl:grid-cols-2 gap-6">
        <WrapperPanel stats={stats} />
        <HotspotPanel stats={stats} />
      </div>

      <div className="grid grid-cols-1 xl:grid-cols-2 gap-6">
        <ModulePanel stats={stats} />
        <EvidencePanel stats={stats} />
      </div>
    </div>
  )
}

/* ------------------------------------------------------------------ System card */

function SystemCard({ system }: { system: SystemStat }) {
  const tone = palette(system.colorKey)
  const total = system.definingFiles + system.usingFiles
  const inUse = total > 0

  // How much of the usage is insulated behind an in-house wrapper. This is the number
  // that decides whether a broker migration is a week or a quarter.
  const shielded = system.usingFiles > 0
    ? Math.round((system.viaWrapperFiles / system.usingFiles) * 100)
    : 0

  return (
    <article
      className={clsx(
        'panel p-4 transition-all',
        inUse ? `${tone.border} hover:shadow-glow-soft` : 'opacity-45',
      )}
    >
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <h3 className={clsx('font-display font-semibold text-base leading-tight', tone.text)}>
            {system.displayName}
          </h3>
          <p className="text-[11px] text-ink-faint mt-0.5">
            {system.vendor} · {system.category.toLowerCase().replace('_', ' ')}
          </p>
        </div>
        <span className={clsx('badge shrink-0', tone.text, tone.border, tone.bgSoft)}>
          {inUse ? `${total} files` : 'not found'}
        </span>
      </div>

      {inUse ? (
        <>
          <div className="mt-3 grid grid-cols-3 gap-2 text-center">
            <Metric label="defines" value={system.definingFiles} className={tone.text} />
            <Metric label="uses" value={system.usingFiles} className="text-ink-bright" />
            <Metric label="destinations" value={system.destinations} className="text-ink-dim" />
          </div>

          {system.usingFiles > 0 && (
            <div className="mt-3">
              <div className="flex justify-between text-[11px] text-ink-dim mb-1">
                <span>reached via wrapper</span>
                <span className="font-mono tabular-nums">
                  {system.viaWrapperFiles}/{system.usingFiles} · {shielded}%
                </span>
              </div>
              <div className="h-1.5 rounded-full bg-deep-edge overflow-hidden">
                <div
                  className={clsx('h-full rounded-full transition-all', tone.bg)}
                  style={{ width: `${shielded}%` }}
                />
              </div>
            </div>
          )}
        </>
      ) : (
        <p className="text-xs text-ink-faint mt-3 leading-relaxed">{system.description}</p>
      )}
    </article>
  )
}

/* ------------------------------------------------------------------ Panels */

function WrapperPanel({ stats }: { stats: StatsResponse }) {
  return (
    <section className="panel">
      <div className="panel-head justify-between">
        <span className="flex items-center gap-2">
          <Layers className="w-4 h-4 text-sys-lime" />
          <span className="panel-title">Widest-Reaching Wrappers</span>
        </span>
        <Link to="/query?q=wrapper-blast-radius" className="text-[11px] text-signal hover:underline">
          blast radius →
        </Link>
      </div>
      <div className="p-4 space-y-2">
        {stats.topWrappers.length === 0 ? (
          <Nothing text="No in-house messaging abstractions found." />
        ) : (
          stats.topWrappers.map((wrapper) => (
            <div
              key={wrapper.fqn}
              className="flex items-center justify-between gap-3 rounded-lg bg-deep-raise/60 px-3 py-2"
            >
              <div className="min-w-0">
                <p className="font-mono text-sm text-sys-lime truncate">{wrapper.simpleName}</p>
                <p className="text-[11px] text-ink-faint truncate">
                  {wrapper.kind.toLowerCase().replace('_', ' ')} · wraps{' '}
                  {wrapper.wraps.join(', ') || 'unknown'}
                </p>
              </div>
              <div className="text-right shrink-0">
                <p className="font-mono text-sm text-ink-bright tabular-nums">
                  {wrapper.dependentFiles}
                </p>
                <p className="text-[10px] text-ink-faint uppercase tracking-wider">dependents</p>
              </div>
            </div>
          ))
        )}
      </div>
    </section>
  )
}

function HotspotPanel({ stats }: { stats: StatsResponse }) {
  return (
    <section className="panel">
      <div className="panel-head justify-between">
        <span className="flex items-center gap-2">
          <Flame className="w-4 h-4 text-sys-ember" />
          <span className="panel-title">Multi-System Hotspots</span>
        </span>
        <Link to="/query?q=dual-stack-files" className="text-[11px] text-signal hover:underline">
          see all →
        </Link>
      </div>
      <div className="p-4 space-y-2">
        {stats.hotspots.length === 0 ? (
          <Nothing text="No file touches more than one system. That is a healthy sign." />
        ) : (
          stats.hotspots.map((hotspot) => (
            <div
              key={hotspot.path}
              className="flex items-center justify-between gap-3 rounded-lg bg-deep-raise/60 px-3 py-2"
            >
              <div className="min-w-0">
                <p className="font-mono text-sm text-ink-bright truncate">{hotspot.fileName}</p>
                <p className="text-[11px] text-ink-faint truncate">{hotspot.module}</p>
              </div>
              <div className="flex gap-1 shrink-0 flex-wrap justify-end">
                {hotspot.systems.map((name) => {
                  const tone = paletteForName(name)
                  return (
                    <span key={name} className={clsx('badge', tone.text, tone.border, tone.bgSoft)}>
                      {name}
                    </span>
                  )
                })}
              </div>
            </div>
          ))
        )}
      </div>
    </section>
  )
}

function ModulePanel({ stats }: { stats: StatsResponse }) {
  const max = Math.max(1, ...stats.modules.map((module) => module.fileCount))

  return (
    <section className="panel">
      <div className="panel-head">
        <MapPin className="w-4 h-4 text-sys-sky" />
        <span className="panel-title">Messaging by Module</span>
      </div>
      <div className="p-4 space-y-2.5">
        {stats.modules.length === 0 ? (
          <Nothing text="No module structure detected — no pom.xml or build.gradle found." />
        ) : (
          stats.modules.map((module) => (
            <div key={module.module}>
              <div className="flex items-center justify-between text-xs mb-1 gap-2">
                <span className="font-mono text-ink truncate">{module.module}</span>
                <span className="flex items-center gap-1.5 shrink-0">
                  {module.systems.map((name) => (
                    <span
                      key={name}
                      className={clsx('w-2 h-2 rounded-full', paletteForName(name).bg)}
                      title={name}
                    />
                  ))}
                  <span className="font-mono text-ink-dim tabular-nums ml-1">
                    {module.fileCount}
                  </span>
                </span>
              </div>
              <div className="h-1.5 rounded-full bg-deep-edge overflow-hidden">
                <div
                  className="h-full rounded-full bg-sys-sky/70"
                  style={{ width: `${(module.fileCount / max) * 100}%` }}
                />
              </div>
            </div>
          ))
        )}
      </div>
    </section>
  )
}

function EvidencePanel({ stats }: { stats: StatsResponse }) {
  const total = stats.evidenceBreakdown.reduce((sum, entry) => sum + entry.count, 0) || 1

  return (
    <section className="panel">
      <div className="panel-head justify-between">
        <span className="flex items-center gap-2">
          <Fingerprint className="w-4 h-4 text-signal" />
          <span className="panel-title">How Findings Were Proven</span>
        </span>
        <Link to="/query?q=evidence-trail" className="text-[11px] text-signal hover:underline">
          audit trail →
        </Link>
      </div>
      <div className="p-4 space-y-2.5">
        {stats.evidenceBreakdown.length === 0 ? (
          <Nothing text="No evidence recorded yet." />
        ) : (
          stats.evidenceBreakdown.map((entry) => (
            <div key={entry.kind}>
              <div className="flex items-center justify-between text-xs mb-1">
                <span className="text-ink">{entry.kind}</span>
                <span className="font-mono text-ink-dim tabular-nums">
                  {entry.count.toLocaleString()}
                </span>
              </div>
              <div className="h-1.5 rounded-full bg-deep-edge overflow-hidden">
                <div
                  className="h-full rounded-full bg-signal/70"
                  style={{ width: `${(entry.count / total) * 100}%` }}
                />
              </div>
            </div>
          ))
        )}
      </div>
    </section>
  )
}

/* ------------------------------------------------------------------ Bits */

export function PageHeading({ title, subtitle }: { title: string; subtitle: string }) {
  return (
    <div>
      <h1 className="font-display text-2xl font-bold text-ink-bright tracking-tight">{title}</h1>
      <p className="text-sm text-ink-dim mt-0.5">{subtitle}</p>
    </div>
  )
}

function SectionHeading({ icon: Icon, title }: { icon: React.ElementType; title: string }) {
  return (
    <h2 className="flex items-center gap-2 text-xs font-semibold uppercase tracking-widest text-ink-dim">
      <Icon className="w-4 h-4" />
      {title}
    </h2>
  )
}

function Tile({
  icon: Icon,
  label,
  value,
  accent,
}: {
  icon: React.ElementType
  label: string
  value: number
  accent: string
}) {
  return (
    <div className="panel p-4">
      <Icon className={clsx('w-4 h-4 mb-2', accent)} />
      <p className="font-display text-2xl font-bold text-ink-bright tabular-nums leading-none">
        {value.toLocaleString()}
      </p>
      <p className="text-[11px] text-ink-dim mt-1 uppercase tracking-wider">{label}</p>
    </div>
  )
}

function Metric({ label, value, className }: { label: string; value: number; className: string }) {
  return (
    <div>
      <p className={clsx('font-mono text-lg font-semibold tabular-nums leading-none', className)}>
        {value}
      </p>
      <p className="text-[10px] text-ink-faint uppercase tracking-wider mt-1">{label}</p>
    </div>
  )
}

function Nothing({ text }: { text: string }) {
  return <p className="text-xs text-ink-faint text-center py-6">{text}</p>
}

function Loading() {
  return (
    <div className="space-y-4">
      <div className="rail" />
      <p className="text-sm text-ink-dim">Reading the graph…</p>
    </div>
  )
}

function Unavailable() {
  return (
    <div className="panel p-8 text-center max-w-lg mx-auto mt-12">
      <AlertTriangle className="w-8 h-8 text-bad mx-auto mb-3" />
      <h2 className="font-display text-lg font-semibold text-ink-bright">Backend unreachable</h2>
      <p className="text-sm text-ink-dim mt-2">
        The API did not answer. Check that the backend and Neo4J containers are running.
      </p>
      <code className="code mt-4 inline-block">docker compose ps</code>
    </div>
  )
}

function Empty() {
  return (
    <div className="panel p-10 text-center max-w-xl mx-auto mt-12">
      <Radar className="w-10 h-10 text-signal mx-auto mb-4" />
      <h2 className="font-display text-xl font-bold text-ink-bright">Nothing scanned yet</h2>
      <p className="text-sm text-ink-dim mt-2 leading-relaxed">
        Point the scanner at a codebase and it will work out which messaging systems are in
        play, which files stand them up, which files depend on them, and what home-grown
        wrappers sit in between.
      </p>
      <Link to="/scan" className="btn btn-primary mt-6">
        <Radar className="w-4 h-4" />
        Run the first scan
      </Link>
    </div>
  )
}
