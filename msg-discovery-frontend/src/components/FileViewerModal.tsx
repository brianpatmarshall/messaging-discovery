import { useCallback, useEffect, useRef, useState } from 'react'
import { AlertTriangle, Loader2, X } from 'lucide-react'
import clsx from 'clsx'
import { getFileContent } from '../services/api'
import { paletteForName } from '../theme/systemColors'
import type { FileContentResponse } from '../types'

interface Props {
  filePath: string
  onClose: () => void
}

/**
 * Source viewer with the scanner's findings marked in the gutter.
 *
 * <p>It opens scrolled to the first flagged line. In a 900-line class the three lines
 * that mention a broker are the only reason anyone opened the file, and making the reader
 * hunt for them undoes the point of recording line numbers in the first place.
 */
export default function FileViewerModal({ filePath, onClose }: Props) {
  const [file, setFile] = useState<FileContentResponse | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const firstHighlight = useRef<HTMLTableRowElement | null>(null)

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    setError(null)

    getFileContent(filePath)
      .then((data) => {
        if (!cancelled) setFile(data)
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setError(err instanceof Error ? err.message : 'Could not load file')
        }
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })

    return () => {
      cancelled = true
    }
  }, [filePath])

  // Scroll to the first finding once the content has painted.
  useEffect(() => {
    if (file && firstHighlight.current) {
      firstHighlight.current.scrollIntoView({ block: 'center' })
    }
  }, [file])

  const onEscape = useCallback(
    (event: KeyboardEvent) => {
      if (event.key === 'Escape') onClose()
    },
    [onClose],
  )

  useEffect(() => {
    document.addEventListener('keydown', onEscape)
    return () => document.removeEventListener('keydown', onEscape)
  }, [onEscape])

  const lines = file?.content.split('\n') ?? []
  const highlights = new Set(file?.highlightLines ?? [])

  // Several findings can land on one line; group them so the gutter shows each line once.
  const findingsByLine = new Map<number, FileContentResponse['findings']>()
  file?.findings.forEach((finding) => {
    const existing = findingsByLine.get(finding.lineNumber) ?? []
    existing.push(finding)
    findingsByLine.set(finding.lineNumber, existing)
  })

  let firstMarked = true

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-6"
      onClick={(event) => {
        if (event.target === event.currentTarget) onClose()
      }}
    >
      <div className="w-full max-w-6xl h-[86vh] panel flex flex-col overflow-hidden shadow-glow">
        <div className="panel-head justify-between">
          <div className="min-w-0">
            <h2 className="text-sm font-semibold text-ink-bright truncate">
              {file?.fileName ?? filePath.split('/').pop()}
            </h2>
            <p className="text-[11px] font-mono text-ink-faint truncate">{filePath}</p>
          </div>
          <div className="flex items-center gap-3 shrink-0">
            {file && (
              <span className="text-[11px] font-mono text-ink-dim">
                {file.lineCount} lines · {highlights.size} flagged
              </span>
            )}
            <button
              type="button"
              onClick={onClose}
              className="p-1 rounded hover:bg-deep-raise text-ink-dim hover:text-ink-bright transition-colors"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>

        <div className="flex-1 overflow-auto">
          {loading && (
            <div className="flex items-center justify-center h-full gap-3 text-ink-dim">
              <Loader2 className="w-5 h-5 animate-spin text-signal" />
              Loading source…
            </div>
          )}

          {error && (
            <div className="flex items-center justify-center h-full">
              <div className="max-w-md text-center rounded-lg border border-bad/40 bg-bad/10 p-6">
                <AlertTriangle className="w-6 h-6 text-bad mx-auto mb-2" />
                <p className="text-bad text-sm font-medium">Could not load file</p>
                <p className="text-ink-dim text-xs mt-1 break-words">{error}</p>
                <p className="text-ink-faint text-[11px] mt-3">
                  The path must sit under one of the backend&apos;s allowed roots.
                </p>
              </div>
            </div>
          )}

          {!loading && !error && file && (
            <table className="w-full font-mono text-xs">
              <tbody>
                {lines.map((line, index) => {
                  const lineNumber = index + 1
                  const marked = highlights.has(lineNumber)
                  const isFirst = marked && firstMarked
                  if (isFirst) firstMarked = false

                  return (
                    <tr
                      key={lineNumber}
                      ref={isFirst ? firstHighlight : undefined}
                      className={clsx(
                        'group',
                        marked ? 'bg-signal/10' : 'hover:bg-deep-raise/40',
                      )}
                    >
                      <td
                        className={clsx(
                          'select-none text-right pr-3 pl-4 w-px whitespace-nowrap border-r',
                          marked
                            ? 'text-signal border-signal/50 font-semibold'
                            : 'text-ink-faint/60 border-deep-edge',
                        )}
                      >
                        {lineNumber}
                      </td>
                      <td className="pl-4 pr-4 whitespace-pre text-ink">
                        {line || ' '}
                        {marked && (
                          <span className="ml-4 inline-flex flex-wrap gap-1 align-middle">
                            {(findingsByLine.get(lineNumber) ?? []).map((finding, i) => {
                              const tone = paletteForName(finding.system)
                              return (
                                <span
                                  key={i}
                                  className={clsx('badge', tone.text, tone.border, tone.bgSoft)}
                                  title={`${finding.role} · ${finding.kind}: ${finding.detail}`}
                                >
                                  {finding.system} · {finding.kind}
                                </span>
                              )
                            })}
                          </span>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          )}
        </div>
      </div>
    </div>
  )
}
