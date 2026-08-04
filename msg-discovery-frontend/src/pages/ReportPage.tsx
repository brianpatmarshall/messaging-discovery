import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  AlertTriangle, Check, ChevronDown, ChevronRight, Copy, Download, FileCode2,
  FileText, Flame, Layers, Link2, Printer, Send, Settings2, Unplug,
} from 'lucide-react'
import clsx from 'clsx'
import { getReport, getReportMarkdown } from '../services/api'
import FileViewerModal from '../components/FileViewerModal'
import { palette, paletteForName, confidenceTone } from '../theme/systemColors'
import { PageHeading } from './Dashboard'
import type { ReportFileEntry, ReportOptions, ReportResponse, ReportSystem } from '../types'

/** Selectable systems. Order matches the backend enum so sections line up. */
const SYSTEM_CHOICES = [
  { id: 'ACTIVEMQ', label: 'ActiveMQ' },
  { id: 'KAFKA', label: 'Kafka' },
  { id: 'JBOSSMQ', label: 'JBossMQ' },
  { id: 'RABBITMQ', label: 'RabbitMQ' },
  { id: 'IBMMQ', label: 'IBM MQ' },
  { id: 'JMS_GENERIC', label: 'Generic JMS' },
  { id: 'HOME_GROWN', label: 'Home-Grown' },
]

/**
 * The report view.
 *
 * <p>Built for a developer who has just been handed the codebase: which files stand
 * messaging up, which files consume it, and — the field that decides most of the work —
 * whether each consumer talks to the broker directly or is insulated behind an in-house
 * wrapper.
 *
 * <p>Rendered on screen, copyable as Markdown, downloadable, and printable. The Markdown
 * comes from the server rather than being re-derived here, so what you copy is exactly
 * what the API returns.
 */
export default function ReportPage() {
  const [selected, setSelected] = useState<string[]>([])
  const [minConfidence, setMinConfidence] = useState(0)
  const [includeEvidence, setIncludeEvidence] = useState(true)
  const [viewing, setViewing] = useState<string | null>(null)
  const [copied, setCopied] = useState(false)
  const [busy, setBusy] = useState(false)

  const options: ReportOptions = useMemo(
    () => ({ systems: selected, minConfidence, includeEvidence }),
    [selected, minConfidence, includeEvidence],
  )

  const { data: report, isLoading, isError } = useQuery({
    queryKey: ['report', options],
    queryFn: () => getReport(options),
  })

  const toggleSystem = (id: string) => {
    setSelected((previous) =>
      previous.includes(id) ? previous.filter((s) => s !== id) : [...previous, id],
    )
  }

  const copyMarkdown = async () => {
    setBusy(true)
    try {
      const markdown = await getReportMarkdown(options)
      await navigator.clipboard.writeText(markdown)
      setCopied(true)
      setTimeout(() => setCopied(false), 2000)
    } catch {
      // Clipboard access is denied outside a secure context; the download always works.
      window.open(markdownUrl(options), '_blank')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-5 animate-rise-in">
      {/* The controls are noise on paper - the printed report should start at the title. */}
      <div className="print:hidden space-y-5">
        <PageHeading
          title="Report"
          subtitle="What defines messaging, what uses it, and what a developer needs to act"
        />

        <section className="panel p-4">
          <div className="flex items-center gap-2 mb-3">
            <Settings2 className="w-4 h-4 text-signal" />
            <span className="panel-title">Report options</span>
          </div>

          <div className="space-y-4">
            <div>
              <p className="text-[11px] uppercase tracking-widest text-ink-faint mb-2">
                Systems — none selected means all
              </p>
              <div className="flex flex-wrap gap-1.5">
                {SYSTEM_CHOICES.map((choice) => {
                  const active = selected.includes(choice.id)
                  const tone = paletteForName(choice.id)
                  return (
                    <button
                      key={choice.id}
                      type="button"
                      onClick={() => toggleSystem(choice.id)}
                      className={clsx(
                        'badge transition-colors',
                        active
                          ? `${tone.text} ${tone.border} ${tone.bgSoft}`
                          : 'border-deep-edge bg-deep-raise text-ink-faint hover:text-ink',
                      )}
                    >
                      {active && <Check className="w-3 h-3" />}
                      {choice.label}
                    </button>
                  )
                })}
                {selected.length > 0 && (
                  <button
                    type="button"
                    onClick={() => setSelected([])}
                    className="badge border-deep-edge bg-deep-raise text-ink-dim hover:text-ink-bright"
                  >
                    clear
                  </button>
                )}
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-6">
              <label className="flex items-center gap-3 text-xs text-ink-dim">
                <span className="whitespace-nowrap">Min confidence</span>
                <input
                  type="range"
                  min={0}
                  max={90}
                  step={5}
                  value={minConfidence}
                  onChange={(event) => setMinConfidence(Number(event.target.value))}
                  className="accent-signal w-40"
                />
                <span className="font-mono text-ink-bright tabular-nums w-8">{minConfidence}</span>
              </label>

              <label className="flex items-center gap-2 text-xs text-ink-dim cursor-pointer">
                <input
                  type="checkbox"
                  checked={includeEvidence}
                  onChange={(event) => setIncludeEvidence(event.target.checked)}
                  className="accent-signal"
                />
                Include line-level evidence
              </label>

              <div className="flex items-center gap-2 ml-auto">
                <button type="button" onClick={copyMarkdown} disabled={busy} className="btn btn-ghost">
                  {copied ? <Check className="w-4 h-4 text-ok" /> : <Copy className="w-4 h-4" />}
                  {copied ? 'Copied' : 'Copy Markdown'}
                </button>
                <a href={markdownUrl(options)} className="btn btn-ghost" download>
                  <Download className="w-4 h-4" />
                  .md
                </a>
                <button type="button" onClick={() => window.print()} className="btn btn-primary">
                  <Printer className="w-4 h-4" />
                  Print / PDF
                </button>
              </div>
            </div>
          </div>
        </section>
      </div>

      {isLoading && <div className="rail" />}
      {isError && (
        <p className="text-sm text-bad py-10 text-center">Could not build the report.</p>
      )}

      {report && report.summary.definingFiles + report.summary.usingFiles === 0 && (
        <section className="panel p-10 text-center">
          <FileText className="w-8 h-8 text-ink-faint mx-auto mb-3" />
          <p className="text-sm text-ink-dim">
            Nothing to report for this selection.
          </p>
          <p className="text-xs text-ink-faint mt-1">
            {minConfidence > 0
              ? `Try lowering the minimum confidence from ${minConfidence}.`
              : 'Run a scan first, or widen the system filter.'}
          </p>
        </section>
      )}

      {report && report.summary.definingFiles + report.summary.usingFiles > 0 && (
        <article className="space-y-6">
          <ReportHeader report={report} />
          <SummaryPanel report={report} />

          {report.systems.map((system) => (
            <SystemSection
              key={system.system}
              system={system}
              includeEvidence={includeEvidence}
              onOpenFile={setViewing}
            />
          ))}

          {report.wrappers.length > 0 && (
            <WrapperSection report={report} onOpenFile={setViewing} />
          )}

          <ActionSection report={report} onOpenFile={setViewing} />
        </article>
      )}

      {viewing && <FileViewerModal filePath={viewing} onClose={() => setViewing(null)} />}
    </div>
  )
}

function markdownUrl(options: ReportOptions): string {
  const params = new URLSearchParams({
    minConfidence: String(options.minConfidence),
    includeEvidence: String(options.includeEvidence),
  })
  if (options.systems.length > 0) params.set('systems', options.systems.join(','))
  return `/api/report/markdown?${params.toString()}`
}

/* ------------------------------------------------------------------ Header */

function ReportHeader({ report }: { report: ReportResponse }) {
  return (
    <header className="border-b border-deep-edge pb-4">
      <h1 className="font-display text-2xl font-bold text-ink-bright">Messaging Estate Report</h1>
      <p className="text-xs text-ink-dim mt-1">
        Generated {new Date(report.generatedAt).toLocaleString()}
      </p>
      {report.projects.length > 0 && (
        <ul className="mt-2 space-y-0.5">
          {report.projects.map((project) => (
            <li key={project.rootPath} className="text-[11px] font-mono text-ink-faint">
              {project.rootPath} — {project.filesWithFindings} files with findings
            </li>
          ))}
        </ul>
      )}
    </header>
  )
}

function SummaryPanel({ report }: { report: ReportResponse }) {
  const s = report.summary
  const direct = s.usingFiles - s.viaWrapperFiles

  return (
    <section className="panel p-4">
      <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-7 gap-3">
        <Stat label="systems" value={s.systemsCovered} />
        <Stat label="define" value={s.definingFiles} accent="text-signal-bright" />
        <Stat label="use" value={s.usingFiles} accent="text-ink-bright" />
        <Stat label="via wrapper" value={s.viaWrapperFiles} accent="text-sys-lime" />
        <Stat label="wrappers" value={s.wrappers} />
        <Stat label="destinations" value={s.destinations} />
        <Stat label="modules" value={s.modules} />
      </div>

      {/* The takeaway in one sentence, for a reader who stops at the summary. */}
      <p className="text-xs text-ink-dim leading-relaxed mt-4 pt-4 border-t border-deep-edge">
        <strong className="text-ink-bright">{s.definingFiles}</strong> file(s) stand messaging
        up — those are what a broker change rewrites. Of{' '}
        <strong className="text-ink-bright">{s.usingFiles}</strong> consuming file(s),{' '}
        <strong className="text-sys-lime">{s.viaWrapperFiles}</strong> reach the broker only
        through an in-house wrapper and would survive a swap untouched, while{' '}
        <strong className="text-warn">{direct}</strong> touch a vendor API directly and need review.
      </p>
    </section>
  )
}

/* ------------------------------------------------------------------ System section */

function SystemSection({
  system,
  includeEvidence,
  onOpenFile,
}: {
  system: ReportSystem
  includeEvidence: boolean
  onOpenFile: (path: string) => void
}) {
  const tone = palette(system.colorKey)

  return (
    <section className="panel overflow-hidden break-inside-avoid">
      <div className={clsx('px-4 py-3 border-b border-deep-edge', tone.bgSoft)}>
        <div className="flex items-baseline justify-between gap-3 flex-wrap">
          <h2 className={clsx('font-display text-lg font-bold', tone.text)}>
            {system.displayName}
          </h2>
          <span className="text-[11px] font-mono text-ink-dim">
            {system.vendor} · {system.category.toLowerCase().replace('_', ' ')}
          </span>
        </div>
        <p className="text-xs text-ink-dim mt-1">{system.description}</p>
        <p className="text-xs text-ink mt-2">
          <strong className={tone.text}>{system.definingCount}</strong> defining ·{' '}
          <strong className="text-ink-bright">{system.usingCount}</strong> using
          {system.viaWrapperCount > 0 && (
            <>
              {' '}(<strong className="text-sys-lime">{system.viaWrapperCount}</strong> via a wrapper)
            </>
          )}
        </p>
      </div>

      <div className="p-4 space-y-5">
        <FileGroup
          title="Defines this system"
          hint={
            system.system === 'HOME_GROWN'
              ? 'The in-house classes that make up this abstraction layer.'
              : 'Connection factories, broker URLs, listener configuration. A migration rewrites these by hand.'
          }
          icon={Unplug}
          files={system.definingFiles}
          includeEvidence={includeEvidence}
          onOpenFile={onOpenFile}
          showAccess={false}
        />
        <FileGroup
          title="Uses this system"
          hint="Consumers. Those marked “via wrapper” never name the broker and would survive a swap."
          icon={Link2}
          files={system.usingFiles}
          includeEvidence={includeEvidence}
          onOpenFile={onOpenFile}
          showAccess
        />

        {system.destinations.length > 0 && (
          <div>
            <SubHeading icon={Send} title="Queues and topics" />
            <div className="flex flex-wrap gap-1.5 mt-2">
              {system.destinations.map((destination) => (
                <span
                  key={destination.name}
                  className="badge border-deep-edge bg-deep-raise text-ink"
                  title={`${destination.kind.toLowerCase()} · ${destination.referencedByFiles} file(s)${
                    destination.modules.length ? ` · ${destination.modules.join(', ')}` : ''
                  }`}
                >
                  {destination.name}
                  <span className="text-ink-faint">
                    {destination.kind === 'TOPIC' ? '⇉' : destination.kind === 'QUEUE' ? '→' : '·'}
                    {destination.referencedByFiles}
                  </span>
                </span>
              ))}
            </div>
          </div>
        )}
      </div>
    </section>
  )
}

function FileGroup({
  title,
  hint,
  icon,
  files,
  includeEvidence,
  onOpenFile,
  showAccess,
}: {
  title: string
  hint: string
  icon: React.ElementType
  files: ReportFileEntry[]
  includeEvidence: boolean
  onOpenFile: (path: string) => void
  showAccess: boolean
}) {
  if (files.length === 0) {
    return null
  }

  return (
    <div>
      <SubHeading icon={icon} title={`${title} (${files.length})`} />
      <p className="text-[11px] text-ink-faint mt-1 mb-2">{hint}</p>
      <div className="space-y-1.5">
        {files.map((file) => (
          <FileRow
            key={file.path + file.access}
            file={file}
            includeEvidence={includeEvidence}
            onOpenFile={onOpenFile}
            showAccess={showAccess}
          />
        ))}
      </div>
    </div>
  )
}

function FileRow({
  file,
  includeEvidence,
  onOpenFile,
  showAccess,
}: {
  file: ReportFileEntry
  includeEvidence: boolean
  onOpenFile: (path: string) => void
  showAccess: boolean
}) {
  // Evidence starts collapsed: the list is what makes the report actionable, but expanded
  // by default it would bury the file list it belongs to.
  const [open, setOpen] = useState(false)
  const tone = confidenceTone(file.confidence)
  const hasEvidence = includeEvidence && file.evidence.length > 0
  const viaWrapper = file.access === 'via wrapper'

  return (
    <div className="rounded-lg bg-deep-raise/50 border border-deep-edge/60 overflow-hidden">
      <div className="flex items-start gap-3 px-3 py-2 flex-wrap">
        {hasEvidence ? (
          <button
            type="button"
            onClick={() => setOpen(!open)}
            className="mt-0.5 text-ink-faint hover:text-ink-bright print:hidden"
            aria-label={open ? 'Hide evidence' : 'Show evidence'}
          >
            {open ? <ChevronDown className="w-3.5 h-3.5" /> : <ChevronRight className="w-3.5 h-3.5" />}
          </button>
        ) : (
          <span className="w-3.5 print:hidden" />
        )}

        <div className="min-w-0 flex-1">
          <button
            type="button"
            onClick={() => onOpenFile(file.path)}
            className="inline-flex items-center gap-1.5 font-mono text-sm text-signal hover:text-signal-bright hover:underline text-left"
            title={file.path}
          >
            <FileCode2 className="w-3.5 h-3.5 shrink-0" />
            {file.fileName}
          </button>
          <p className="text-[11px] font-mono text-ink-faint truncate mt-0.5">
            {file.fqn || file.path}
          </p>
          {file.topEvidence && (
            <p className="text-[11px] text-ink-dim mt-1">{file.topEvidence}</p>
          )}
          {file.destinations.length > 0 && (
            <p className="text-[11px] text-ink-faint mt-1">
              destinations:{' '}
              <span className="font-mono text-ink-dim">{file.destinations.join(', ')}</span>
            </p>
          )}
        </div>

        <div className="flex items-center gap-1.5 shrink-0 flex-wrap justify-end">
          {file.module && (
            <span className="badge border-deep-edge bg-deep-void text-ink-dim">{file.module}</span>
          )}
          {showAccess && (
            <span
              className={clsx(
                'badge',
                viaWrapper
                  ? 'text-sys-lime border-sys-lime/40 bg-sys-lime/10'
                  : 'text-warn border-warn/40 bg-warn/10',
              )}
              title={
                viaWrapper
                  ? 'Reaches the broker only through an in-house wrapper'
                  : 'Touches the vendor API directly'
              }
            >
              {viaWrapper && <Layers className="w-3 h-3" />}
              {viaWrapper && file.viaWrappers.length > 0
                ? `via ${file.viaWrappers.join(', ')}`
                : file.access}
            </span>
          )}
          <span className={clsx('badge tabular-nums', tone.className)}>{file.confidence}</span>
        </div>
      </div>

      {hasEvidence && (
        <div className={clsx('border-t border-deep-edge/60 bg-deep-void/60 px-3 py-2', !open && 'hidden print:block')}>
          <ul className="space-y-1">
            {file.evidence.map((evidence, index) => (
              <li key={index} className="text-[11px] font-mono flex gap-2">
                <span className="text-ink-faint shrink-0 w-14 text-right tabular-nums">
                  {evidence.line > 0 ? `line ${evidence.line}` : '—'}
                </span>
                <span className="text-ink-dim shrink-0">{evidence.kind}</span>
                <span className="text-ink break-all">{evidence.detail}</span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  )
}

/* ------------------------------------------------------------------ Wrappers */

function WrapperSection({
  report,
  onOpenFile,
}: {
  report: ReportResponse
  onOpenFile: (path: string) => void
}) {
  return (
    <section className="panel overflow-hidden break-inside-avoid">
      <div className="panel-head">
        <Layers className="w-4 h-4 text-sys-lime" />
        <span className="panel-title">In-house wrappers</span>
      </div>
      <div className="p-4 space-y-4">
        <p className="text-xs text-ink-dim">
          Local classes that hide a broker behind their own API. Everything listed under them
          depends on that broker without naming it.
        </p>
        {report.wrappers.map((wrapper) => (
          <div key={wrapper.fqn} className="rounded-lg bg-deep-raise/50 border border-deep-edge/60 p-3">
            <div className="flex items-start justify-between gap-3 flex-wrap">
              <div className="min-w-0">
                <button
                  type="button"
                  onClick={() => onOpenFile(wrapper.path)}
                  className="font-mono text-sm text-sys-lime hover:underline"
                >
                  {wrapper.simpleName}
                </button>
                <p className="text-[11px] font-mono text-ink-faint truncate">{wrapper.fqn}</p>
                <p className="text-[11px] text-ink-dim mt-1">
                  {wrapper.kind.toLowerCase().replace('_', ' ')} over{' '}
                  <span className="text-ink">{wrapper.wraps.join(', ')}</span>
                </p>
                {wrapper.apiMethods.length > 0 && (
                  <p className="text-[11px] font-mono text-ink-faint mt-1">
                    api: {wrapper.apiMethods.map((m) => `${m}()`).join(', ')}
                  </p>
                )}
              </div>
              <div className="text-right shrink-0">
                <p className="font-mono text-lg text-ink-bright tabular-nums leading-none">
                  {wrapper.dependentCount}
                </p>
                <p className="text-[10px] uppercase tracking-wider text-ink-faint mt-1">
                  dependents
                </p>
              </div>
            </div>

            {wrapper.dependents.length > 0 && (
              <div className="mt-3 pt-3 border-t border-deep-edge/60 flex flex-wrap gap-1.5">
                {wrapper.dependents.map((dependent) => (
                  <button
                    key={dependent.path}
                    type="button"
                    onClick={() => onOpenFile(dependent.path)}
                    className="badge border-deep-edge bg-deep-void text-ink hover:text-signal"
                    title={`${dependent.path} · ${dependent.callCount} call site(s), first at line ${dependent.firstLine}`}
                  >
                    {dependent.fileName}
                    <span className="text-ink-faint">×{dependent.callCount}</span>
                  </button>
                ))}
                {wrapper.dependentCount > wrapper.dependents.length && (
                  <span className="badge border-deep-edge bg-deep-void text-ink-faint">
                    +{wrapper.dependentCount - wrapper.dependents.length} more
                  </span>
                )}
              </div>
            )}
          </div>
        ))}
      </div>
    </section>
  )
}

/* ------------------------------------------------------------------ Actions */

function ActionSection({
  report,
  onOpenFile,
}: {
  report: ReportResponse
  onOpenFile: (path: string) => void
}) {
  const { leakyAbstractions, hardcodedEndpoints, multiSystemFiles } = report
  if (!leakyAbstractions.length && !hardcodedEndpoints.length && !multiSystemFiles.length) {
    return null
  }

  return (
    <section className="panel overflow-hidden break-inside-avoid">
      <div className="panel-head">
        <AlertTriangle className="w-4 h-4 text-warn" />
        <span className="panel-title">Things worth looking at</span>
      </div>
      <div className="p-4 space-y-5">
        {leakyAbstractions.length > 0 && (
          <div>
            <SubHeading icon={Unplug} title={`Files that bypass their own wrapper (${leakyAbstractions.length})`} />
            <p className="text-[11px] text-ink-faint mt-1 mb-2">
              Each uses an in-house abstraction and reaches past it to the vendor API — the files
              a broker change would break despite the wrapper.
            </p>
            <div className="space-y-1.5">
              {leakyAbstractions.map((leak) => (
                <button
                  key={leak.path + leak.system}
                  type="button"
                  onClick={() => onOpenFile(leak.path)}
                  className="w-full text-left rounded-lg bg-deep-raise/50 border border-deep-edge/60 px-3 py-2 hover:border-warn/40"
                >
                  <span className="font-mono text-sm text-ink-bright">{leak.fileName}</span>
                  <span className="text-[11px] text-ink-dim ml-2">
                    {leak.module} · {leak.system} · bypasses{' '}
                    <span className="font-mono text-sys-lime">{leak.wrapper}</span>
                  </span>
                  <p className="text-[11px] text-ink-faint mt-0.5">{leak.directUsage}</p>
                </button>
              ))}
            </div>
          </div>
        )}

        {hardcodedEndpoints.length > 0 && (
          <div>
            <SubHeading icon={Send} title={`Hardcoded broker endpoints (${hardcodedEndpoints.length})`} />
            <p className="text-[11px] text-ink-faint mt-1 mb-2">
              Each one is a deployment that cannot move without a code change.
            </p>
            <div className="overflow-auto rounded-lg border border-deep-edge">
              <table className="data-table">
                <thead>
                  <tr>
                    <th>system</th>
                    <th>endpoint</th>
                    <th>file</th>
                    <th>line</th>
                  </tr>
                </thead>
                <tbody>
                  {hardcodedEndpoints.map((endpoint, index) => {
                    const tone = paletteForName(endpoint.system)
                    return (
                      <tr key={index}>
                        <td>
                          <span className={clsx('badge', tone.text, tone.border, tone.bgSoft)}>
                            {endpoint.system}
                          </span>
                        </td>
                        <td className="text-ink-bright break-all">{endpoint.endpoint}</td>
                        <td>
                          <button
                            type="button"
                            onClick={() => onOpenFile(endpoint.path)}
                            className="text-signal hover:underline"
                            title={endpoint.path}
                          >
                            {endpoint.fileName}
                          </button>
                        </td>
                        <td className="tabular-nums text-ink-dim">{endpoint.line || '—'}</td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          </div>
        )}

        {multiSystemFiles.length > 0 && (
          <div>
            <SubHeading icon={Flame} title={`Files touching multiple systems (${multiSystemFiles.length})`} />
            <p className="text-[11px] text-ink-faint mt-1 mb-2">
              Hardest to move, easiest to overlook.
            </p>
            <div className="space-y-1.5">
              {multiSystemFiles.map((hotspot) => (
                <button
                  key={hotspot.path}
                  type="button"
                  onClick={() => onOpenFile(hotspot.path)}
                  className="w-full flex items-center justify-between gap-3 rounded-lg bg-deep-raise/50 border border-deep-edge/60 px-3 py-2 hover:border-sys-ember/40 text-left"
                >
                  <span className="min-w-0">
                    <span className="font-mono text-sm text-ink-bright">{hotspot.fileName}</span>
                    <span className="text-[11px] text-ink-faint ml-2">{hotspot.module}</span>
                  </span>
                  <span className="flex gap-1 shrink-0 flex-wrap justify-end">
                    {hotspot.systems.map((name) => {
                      const tone = paletteForName(name)
                      return (
                        <span key={name} className={clsx('badge', tone.text, tone.border, tone.bgSoft)}>
                          {name}
                        </span>
                      )
                    })}
                  </span>
                </button>
              ))}
            </div>
          </div>
        )}
      </div>
    </section>
  )
}

/* ------------------------------------------------------------------ Bits */

function SubHeading({ icon: Icon, title }: { icon: React.ElementType; title: string }) {
  return (
    <h3 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-widest text-ink-dim">
      <Icon className="w-3.5 h-3.5" />
      {title}
    </h3>
  )
}

function Stat({ label, value, accent }: { label: string; value: number; accent?: string }) {
  return (
    <div className="text-center">
      <p className={clsx('font-display text-xl font-bold tabular-nums leading-none', accent ?? 'text-ink-bright')}>
        {value.toLocaleString()}
      </p>
      <p className="text-[10px] text-ink-faint uppercase tracking-wider mt-1">{label}</p>
    </div>
  )
}
