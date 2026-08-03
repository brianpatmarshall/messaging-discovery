import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import {
  AlertTriangle, CheckCircle2, FolderSearch, Layers, Play, Radar, Send, Square, Trash2,
} from 'lucide-react'
import clsx from 'clsx'
import { clearEverything } from '../services/api'
import { useScanStream } from '../hooks/useScanStream'
import { palette } from '../theme/systemColors'
import { PageHeading } from './Dashboard'

/**
 * Scan launcher with live progress.
 *
 * <p>Progress is streamed rather than polled because a scan of a large monorepo runs for
 * minutes, and a request that simply hangs for that long is indistinguishable from a
 * crash. The phase label matters as much as the bar: "resolving wrapper call sites"
 * explains why the file counter has stopped moving.
 */
export default function ScanPage() {
  const queryClient = useQueryClient()
  const [projectPath, setProjectPath] = useState('')
  const [clearFirst, setClearFirst] = useState(true)
  const [resetting, setResetting] = useState(false)

  const scan = useScanStream()

  const launch = (event: React.FormEvent) => {
    event.preventDefault()
    const path = projectPath.trim()
    if (!path || scan.running) return
    scan.start(path, clearFirst)
  }

  // The dashboard and every query read from the graph the scan just rewrote.
  if (scan.complete) {
    queryClient.invalidateQueries()
  }

  const resetGraph = async () => {
    setResetting(true)
    try {
      await clearEverything()
      scan.reset()
      queryClient.invalidateQueries()
    } finally {
      setResetting(false)
    }
  }

  return (
    <div className="space-y-6 animate-rise-in max-w-5xl">
      <PageHeading
        title="Scan a Codebase"
        subtitle="Walk a project and map its messaging systems, wrappers and destinations"
      />

      <section className="panel p-5">
        <form onSubmit={launch} className="space-y-4">
          <div>
            <label htmlFor="projectPath" className="block text-xs text-ink-dim mb-2 uppercase tracking-wider">
              Project root
            </label>
            <div className="flex gap-2">
              <div className="relative flex-1">
                <FolderSearch className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-ink-faint" />
                <input
                  id="projectPath"
                  type="text"
                  value={projectPath}
                  onChange={(event) => setProjectPath(event.target.value)}
                  placeholder="/src/my-app"
                  disabled={scan.running}
                  className="w-full pl-9 font-mono text-sm"
                />
              </div>
              {scan.running ? (
                <button type="button" onClick={scan.stop} className="btn btn-danger">
                  <Square className="w-4 h-4" />
                  Stop
                </button>
              ) : (
                <button type="submit" disabled={!projectPath.trim()} className="btn btn-primary">
                  <Play className="w-4 h-4" />
                  Start scan
                </button>
              )}
            </div>
            <p className="text-[11px] text-ink-faint mt-2">
              A path as the <em>backend</em> sees it. Under Docker your source tree is
              mounted at <code className="code">/src</code>, so a project at{' '}
              <code className="code">~/src/my-app</code> on the host is{' '}
              <code className="code">/src/my-app</code> here.
            </p>
          </div>

          <label className="flex items-center gap-2 cursor-pointer w-fit">
            <input
              type="checkbox"
              checked={clearFirst}
              onChange={(event) => setClearFirst(event.target.checked)}
              disabled={scan.running}
              className="accent-signal"
            />
            <span className="text-xs text-ink-dim">
              Clear previous results for this path first
              <span className="text-ink-faint"> — keeps deleted files out of the graph</span>
            </span>
          </label>
        </form>
      </section>

      {(scan.running || scan.event) && !scan.complete && !scan.error && <Progress scan={scan} />}
      {scan.error && <Failure message={scan.error} />}
      {scan.complete && scan.result && <Summary result={scan.result} />}

      <section className="panel p-4">
        <h3 className="text-xs font-semibold uppercase tracking-widest text-ink-dim mb-3">
          What gets looked at
        </h3>
        <div className="grid sm:grid-cols-3 gap-3 text-xs">
          <Detail
            title="Java sources"
            body="Imports, type references, listener annotations, object construction, broker
                  URLs in literals, and the JMS/Kafka API calls themselves."
          />
          <Detail
            title="Config & build"
            body="Broker URLs and bootstrap servers in .properties, .yml and .xml; messaging
                  client dependencies in pom.xml and build.gradle."
          />
          <Detail
            title="In-house wrappers"
            body="Local classes that hide a broker behind their own API — then every file
                  calling them is linked to the broker underneath."
          />
        </div>
        <p className="text-[11px] text-ink-faint mt-4">
          Skipped: <code className="code">target</code>, <code className="code">build</code>,{' '}
          <code className="code">node_modules</code>, <code className="code">.git</code>,{' '}
          <code className="code">.gradle</code>. Re-scanning is safe and idempotent.
        </p>
      </section>

      <section className="flex items-center justify-between panel p-4">
        <div>
          <h3 className="text-sm text-ink-bright font-medium">Reset the graph</h3>
          <p className="text-xs text-ink-dim mt-0.5">
            Removes every scanned project, finding and wrapper. Cannot be undone.
          </p>
        </div>
        <button
          type="button"
          onClick={resetGraph}
          disabled={resetting || scan.running}
          className="btn btn-danger shrink-0"
        >
          <Trash2 className="w-4 h-4" />
          {resetting ? 'Clearing…' : 'Clear all'}
        </button>
      </section>
    </div>
  )
}

/* ------------------------------------------------------------------ Progress */

function Progress({ scan }: { scan: ReturnType<typeof useScanStream> }) {
  const { event, phaseLabel, percent, indeterminate, recentFiles } = scan

  return (
    <section className="panel p-5 border-signal/40 shadow-glow-soft">
      <div className="flex items-center gap-3 mb-4">
        <Radar className="w-5 h-5 text-signal animate-pulse-slow" />
        <div className="flex-1 min-w-0">
          <p className="text-sm font-medium text-signal-bright">{phaseLabel}</p>
          {event && event.totalFiles > 0 && (
            <p className="text-[11px] font-mono text-ink-dim mt-0.5 truncate">
              file {event.fileIndex.toLocaleString()} of {event.totalFiles.toLocaleString()}
              {' · '}
              {event.filesWithFindings.toLocaleString()} with findings
              {' · '}
              {event.evidenceFound.toLocaleString()} observations
            </p>
          )}
        </div>
        <span className="flex items-center gap-1.5 text-[11px] font-mono text-ok shrink-0">
          <span className="dot dot-live" />
          LIVE
        </span>
      </div>

      {indeterminate ? (
        <div className="rail" />
      ) : (
        <>
          <div className="h-1.5 rounded-full bg-deep-edge overflow-hidden">
            <div
              className="h-full rounded-full bg-signal transition-all duration-200"
              style={{ width: `${percent}%` }}
            />
          </div>
          <p className="text-[11px] font-mono text-ink-dim text-right mt-1 tabular-nums">
            {percent}%
          </p>
        </>
      )}

      {recentFiles.length > 0 && (
        <div className="mt-4">
          <p className="text-[10px] uppercase tracking-widest text-ink-faint mb-1.5">
            Recently processed
          </p>
          <div className="bg-deep-void rounded-lg border border-deep-edge p-3 h-40 overflow-hidden flex flex-col justify-end">
            {recentFiles.map((file, index) => (
              <p
                key={`${file}-${index}`}
                className={clsx(
                  'font-mono text-[11px] truncate leading-relaxed',
                  index === recentFiles.length - 1 ? 'text-signal' : 'text-ink-faint',
                )}
              >
                {index === recentFiles.length - 1 ? '▸ ' : '  '}
                {file}
              </p>
            ))}
          </div>
        </div>
      )}
    </section>
  )
}

/* ------------------------------------------------------------------ Outcome */

function Failure({ message }: { message: string }) {
  return (
    <section className="panel p-5 border-bad/40">
      <div className="flex items-start gap-3">
        <AlertTriangle className="w-5 h-5 text-bad shrink-0 mt-0.5" />
        <div>
          <p className="text-sm font-medium text-bad">Scan failed</p>
          <p className="text-xs text-ink-dim mt-1 font-mono break-words">{message}</p>
        </div>
      </div>
    </section>
  )
}

function Summary({ result }: { result: NonNullable<ReturnType<typeof useScanStream>['result']> }) {
  return (
    <section className="panel p-5 border-ok/40 space-y-5 animate-rise-in">
      <div className="flex items-start gap-3">
        <CheckCircle2 className="w-5 h-5 text-ok shrink-0 mt-0.5" />
        <div className="flex-1 min-w-0">
          <p className="text-sm font-medium text-ok">
            Scanned {result.projectName} in {((result.durationMillis ?? 0) / 1000).toFixed(1)}s
          </p>
          <p className="text-[11px] font-mono text-ink-faint mt-0.5 truncate">
            {result.projectPath}
          </p>
        </div>
        <Link to="/query" className="btn btn-primary shrink-0">
          Explore findings
        </Link>
      </div>

      <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-7 gap-3">
        <Stat label="java files" value={result.javaFilesScanned} />
        <Stat label="config files" value={result.configFilesScanned} />
        <Stat label="build files" value={result.buildFilesScanned} />
        <Stat label="with findings" value={result.filesWithFindings} highlight />
        <Stat label="wrappers" value={result.wrapperCount} highlight />
        <Stat label="destinations" value={result.destinationCount} highlight />
        <Stat label="observations" value={result.evidenceCount} />
      </div>

      {result.systems && result.systems.length > 0 && (
        <div>
          <p className="text-[10px] uppercase tracking-widest text-ink-faint mb-2">
            Systems found
          </p>
          <div className="grid sm:grid-cols-2 lg:grid-cols-3 gap-2">
            {result.systems.map((system) => {
              const tone = palette(system.colorKey)
              return (
                <div
                  key={system.system}
                  className={clsx(
                    'flex items-center justify-between gap-3 rounded-lg px-3 py-2 border',
                    tone.border,
                    tone.bgSoft,
                  )}
                >
                  <span className={clsx('text-sm font-medium truncate', tone.text)}>
                    {system.displayName}
                  </span>
                  <span className="flex items-center gap-2.5 text-[11px] font-mono text-ink-dim shrink-0">
                    <span title="files that define it" className="flex items-center gap-1">
                      <Send className="w-3 h-3" />
                      {system.definingFiles}
                    </span>
                    <span title="files that use it" className="flex items-center gap-1">
                      <Radar className="w-3 h-3" />
                      {system.usingFiles}
                    </span>
                    {system.viaWrapperFiles > 0 && (
                      <span title="reached only via a wrapper" className="flex items-center gap-1 text-sys-lime">
                        <Layers className="w-3 h-3" />
                        {system.viaWrapperFiles}
                      </span>
                    )}
                  </span>
                </div>
              )
            })}
          </div>
        </div>
      )}
    </section>
  )
}

function Stat({ label, value, highlight }: { label: string; value?: number; highlight?: boolean }) {
  return (
    <div className="text-center">
      <p
        className={clsx(
          'font-display text-xl font-bold tabular-nums leading-none',
          highlight ? 'text-signal-bright' : 'text-ink-bright',
        )}
      >
        {(value ?? 0).toLocaleString()}
      </p>
      <p className="text-[10px] text-ink-faint uppercase tracking-wider mt-1">{label}</p>
    </div>
  )
}

function Detail({ title, body }: { title: string; body: string }) {
  return (
    <div className="rounded-lg bg-deep-raise/60 p-3">
      <p className="text-ink-bright font-medium mb-1">{title}</p>
      <p className="text-ink-dim leading-relaxed">{body}</p>
    </div>
  )
}
