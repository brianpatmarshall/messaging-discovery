import { useRef, useState } from 'react'
import { ChevronRight, Loader2, X } from 'lucide-react'
import { runQuery } from '../services/api'
import ResultsTable from './ResultsTable'
import FileViewerModal from './FileViewerModal'
import type { QueryResponse } from '../types'

/**
 * Always-present Cypher prompt at the foot of the app.
 *
 * <p>Lives in the shell rather than on the query page so a question that occurs to you
 * while reading the dashboard can be answered on the spot. Results slide up over the
 * content instead of replacing it, so you keep your place.
 */
export default function CypherBar() {
  const [command, setCommand] = useState('')
  const [history, setHistory] = useState<string[]>([])
  const [historyIndex, setHistoryIndex] = useState(-1)
  const [running, setRunning] = useState(false)
  const [result, setResult] = useState<QueryResponse | null>(null)
  const [open, setOpen] = useState(false)
  const [viewing, setViewing] = useState<string | null>(null)
  const inputRef = useRef<HTMLInputElement>(null)

  const submit = async (event: React.FormEvent) => {
    event.preventDefault()
    const cypher = command.trim()
    if (!cypher || running) return

    setHistory((previous) => [...previous, cypher])
    setHistoryIndex(-1)
    setCommand('')
    setRunning(true)

    try {
      setResult(await runQuery(cypher))
      setOpen(true)
    } finally {
      setRunning(false)
      inputRef.current?.focus()
    }
  }

  // Shell-style history: Up walks backwards, Down walks forwards, Escape closes results.
  const onKeyDown = (event: React.KeyboardEvent) => {
    if (event.key === 'Escape') {
      setOpen(false)
      return
    }
    if (event.key === 'ArrowUp' && history.length) {
      event.preventDefault()
      const next = Math.min(historyIndex + 1, history.length - 1)
      setHistoryIndex(next)
      setCommand(history[history.length - 1 - next] ?? '')
    }
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      const next = historyIndex - 1
      setHistoryIndex(next)
      setCommand(next < 0 ? '' : history[history.length - 1 - next] ?? '')
    }
  }

  return (
    <>
      {result && open && (
        <div className="border-t border-signal/30 bg-deep-panel max-h-[52vh] overflow-auto animate-rise-in">
          <div className="flex items-center justify-between px-4 py-2 border-b border-deep-edge sticky top-0 bg-deep-panel z-20">
            <span className="text-xs font-mono text-ink-dim">Ad-hoc result</span>
            <button
              type="button"
              onClick={() => setOpen(false)}
              className="p-1 rounded hover:bg-deep-raise text-ink-dim hover:text-ink-bright"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
          <div className="p-4">
            <ResultsTable data={result} onOpenFile={setViewing} />
          </div>
        </div>
      )}

      <footer className="shrink-0 border-t border-deep-edge bg-deep-base/90 backdrop-blur px-4 py-2">
        <form onSubmit={submit} className="flex items-center gap-2">
          <ChevronRight className="w-4 h-4 text-signal shrink-0" />
          <span className="font-mono text-xs text-sys-lime shrink-0">cypher</span>
          <span className="font-mono text-xs text-ink-faint shrink-0">$</span>
          <input
            ref={inputRef}
            type="text"
            value={command}
            onChange={(event) => setCommand(event.target.value)}
            onKeyDown={onKeyDown}
            disabled={running}
            placeholder="MATCH (f:File)-[:USES]->(s:MessagingSystem) RETURN s.name, count(f) ORDER BY count(f) DESC"
            className="flex-1 min-w-0 !bg-transparent !border-none !ring-0 !px-0 font-mono text-xs"
          />
          {running ? (
            <Loader2 className="w-4 h-4 text-signal animate-spin shrink-0" />
          ) : result && !open ? (
            <button
              type="button"
              onClick={() => setOpen(true)}
              className="text-xs font-mono text-signal hover:underline shrink-0"
            >
              show {result.rowCount ?? 0} rows
            </button>
          ) : (
            <span className="text-[11px] font-mono text-ink-faint shrink-0 hidden sm:block">
              ↵ run · ↑ history
            </span>
          )}
        </form>
      </footer>

      {viewing && <FileViewerModal filePath={viewing} onClose={() => setViewing(null)} />}
    </>
  )
}
