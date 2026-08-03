import { useCallback, useEffect, useRef, useState } from 'react'
import { scanStreamUrl } from '../services/api'
import type { ScanProgressEvent, ScanResponse } from '../types'

/** Human-readable phase labels. The raw enum names are for the wire, not the user. */
const PHASE_LABELS: Record<string, string> = {
  CLEARING: 'Clearing previous results',
  PARSING_JAVA: 'Parsing Java sources',
  SCANNING_CONFIG: 'Reading configuration',
  SCANNING_BUILD: 'Reading build files',
  DETECTING_WRAPPERS: 'Detecting home-grown wrappers',
  RESOLVING_WRAPPER_USAGE: 'Resolving wrapper call sites',
  WRITING_GRAPH: 'Writing to Neo4J',
  COMPLETE: 'Complete',
  ERROR: 'Failed',
}

/**
 * Phases where a percentage is meaningless because the work is over data already in
 * memory rather than over files. Showing a stalled bar during these reads as a hang,
 * so the UI switches to an indeterminate rail instead.
 */
const INDETERMINATE_PHASES = new Set([
  'CLEARING', 'DETECTING_WRAPPERS', 'RESOLVING_WRAPPER_USAGE', 'WRITING_GRAPH',
])

export interface ScanStreamState {
  running: boolean
  complete: boolean
  event: ScanProgressEvent | null
  result: ScanResponse | null
  error: string | null
  recentFiles: string[]
  phaseLabel: string
  percent: number
  indeterminate: boolean
  start: (projectPath: string, clearFirst: boolean) => void
  stop: () => void
  reset: () => void
}

/**
 * Consumes the scan SSE stream.
 *
 * <p>Keeps only a short rolling window of file names. The stream can deliver tens of
 * thousands of frames over a large scan, and retaining them all would grow the React tree
 * without bound for a ticker nobody reads more than twelve lines of.
 */
export function useScanStream(): ScanStreamState {
  const [running, setRunning] = useState(false)
  const [complete, setComplete] = useState(false)
  const [event, setEvent] = useState<ScanProgressEvent | null>(null)
  const [result, setResult] = useState<ScanResponse | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [recentFiles, setRecentFiles] = useState<string[]>([])
  const sourceRef = useRef<EventSource | null>(null)

  const stop = useCallback(() => {
    sourceRef.current?.close()
    sourceRef.current = null
    setRunning(false)
  }, [])

  const reset = useCallback(() => {
    stop()
    setComplete(false)
    setEvent(null)
    setResult(null)
    setError(null)
    setRecentFiles([])
  }, [stop])

  const start = useCallback(
    (projectPath: string, clearFirst: boolean) => {
      reset()
      setRunning(true)

      const source = new EventSource(scanStreamUrl(projectPath, clearFirst))
      sourceRef.current = source

      source.addEventListener('progress', (message) => {
        try {
          const data: ScanProgressEvent = JSON.parse((message as MessageEvent).data)
          setEvent(data)
          if (data.fileName) {
            setRecentFiles((previous) => [...previous, data.fileName].slice(-14))
          }
        } catch {
          // A malformed frame is not worth aborting a multi-minute scan over.
        }
      })

      source.addEventListener('complete', (message) => {
        try {
          const data: ScanProgressEvent = JSON.parse((message as MessageEvent).data)
          setEvent(data)
          setResult(data.result ?? null)
        } catch {
          /* ignore */
        }
        setComplete(true)
        stop()
      })

      source.addEventListener('error', (message) => {
        try {
          const data: ScanProgressEvent = JSON.parse((message as MessageEvent).data)
          setError(data.error ?? 'Scan failed')
        } catch {
          setError('Lost connection to the scan stream')
        }
        stop()
      })

      // Fires for transport-level problems too, where there is no payload to read.
      source.onerror = () => {
        setError((previous) => previous ?? 'Lost connection to the scan stream')
        stop()
      }
    },
    [reset, stop],
  )

  // Close the stream if the user navigates away mid-scan.
  useEffect(() => () => sourceRef.current?.close(), [])

  const phase = event?.phase ?? ''
  const indeterminate = running && (INDETERMINATE_PHASES.has(phase) || !event?.totalFiles)
  const percent =
    event?.totalFiles && event.totalFiles > 0
      ? Math.min(100, Math.round((event.fileIndex / event.totalFiles) * 100))
      : 0

  return {
    running,
    complete,
    event,
    result,
    error,
    recentFiles,
    phaseLabel: PHASE_LABELS[phase] ?? (running ? 'Working' : 'Idle'),
    percent,
    indeterminate,
    start,
    stop,
    reset,
  }
}
