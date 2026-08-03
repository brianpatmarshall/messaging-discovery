import { useEffect, useMemo, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { useSearchParams } from 'react-router-dom'
import {
  Boxes, Fingerprint, Layers, Loader2, Play, Route, Send, TerminalSquare,
} from 'lucide-react'
import clsx from 'clsx'
import { getPreCannedQueries, runPreCannedQuery, runQuery } from '../services/api'
import ResultsTable from '../components/ResultsTable'
import FileViewerModal from '../components/FileViewerModal'
import { PageHeading } from './Dashboard'
import type { PreCannedQuery, QueryResponse } from '../types'

/** Category presentation. Order here is the order they appear in the rail. */
const CATEGORIES: Record<string, { icon: React.ElementType; tone: string; blurb: string }> = {
  INVENTORY: {
    icon: Boxes,
    tone: 'text-sys-sky',
    blurb: 'What is here and who touches it',
  },
  WRAPPERS: {
    icon: Layers,
    tone: 'text-sys-lime',
    blurb: 'The in-house layer and its reach',
  },
  DESTINATIONS: {
    icon: Send,
    tone: 'text-sys-amber',
    blurb: 'Queues, topics and who shares them',
  },
  MIGRATION: {
    icon: Route,
    tone: 'text-sys-ember',
    blurb: 'What a broker change would cost',
  },
  EVIDENCE: {
    icon: Fingerprint,
    tone: 'text-signal',
    blurb: 'Why the tool believes each finding',
  },
}

const CATEGORY_ORDER = ['INVENTORY', 'WRAPPERS', 'DESTINATIONS', 'MIGRATION', 'EVIDENCE']

/**
 * Query console: curated questions on the left, an editable Cypher pane on the right.
 *
 * <p>Selecting a curated query also loads its Cypher into the editor. That is deliberate -
 * most people arrive unable to write Cypher and leave able to modify it, because every
 * canned query is a worked example sitting one keystroke away from being their own.
 */
export default function QueryPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const [cypher, setCypher] = useState('')
  const [selected, setSelected] = useState<string | null>(null)
  const [result, setResult] = useState<QueryResponse | null>(null)
  const [viewing, setViewing] = useState<string | null>(null)

  const { data: queries } = useQuery({
    queryKey: ['precanned'],
    queryFn: getPreCannedQueries,
    staleTime: Infinity, // The curated set is compiled in; it cannot change at runtime.
  })

  const preCanned = useMutation({
    mutationFn: runPreCannedQuery,
    onSuccess: setResult,
  })

  const adHoc = useMutation({
    mutationFn: runQuery,
    onSuccess: setResult,
  })

  const grouped = useMemo(() => {
    const groups = new Map<string, PreCannedQuery[]>()
    queries?.forEach((query) => {
      const list = groups.get(query.category) ?? []
      list.push(query)
      groups.set(query.category, list)
    })
    return groups
  }, [queries])

  const select = (query: PreCannedQuery) => {
    setSelected(query.id)
    setCypher(query.cypher)
    preCanned.mutate(query.id)
    // Reflect the selection in the URL so dashboard links and browser history work.
    setSearchParams({ q: query.id }, { replace: true })
  }

  // Deep link from the dashboard: ?q=hidden-dependencies runs it on arrival.
  useEffect(() => {
    const wanted = searchParams.get('q')
    if (!wanted || !queries || selected === wanted) return
    const query = queries.find((candidate) => candidate.id === wanted)
    if (query) {
      setSelected(query.id)
      setCypher(query.cypher)
      preCanned.mutate(query.id)
    }
    // preCanned is a stable mutation object; re-running on its identity would loop.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [searchParams, queries])

  const runEditor = (event: React.FormEvent) => {
    event.preventDefault()
    if (!cypher.trim()) return
    setSelected(null)
    setSearchParams({}, { replace: true })
    adHoc.mutate(cypher.trim())
  }

  const busy = preCanned.isPending || adHoc.isPending
  const activeQuery = queries?.find((query) => query.id === selected)

  return (
    <div className="space-y-5 animate-rise-in">
      <PageHeading
        title="Query Console"
        subtitle="Curated questions about the estate, and a Cypher pane when they run out"
      />

      <div className="grid grid-cols-1 xl:grid-cols-[300px_minmax(0,1fr)] gap-5">
        {/* ------------------------------------------------ Curated rail */}
        <aside className="panel overflow-hidden self-start xl:sticky xl:top-4">
          <div className="panel-head">
            <TerminalSquare className="w-4 h-4 text-signal" />
            <span className="panel-title">Curated Questions</span>
          </div>
          <div className="max-h-[70vh] overflow-y-auto p-3 space-y-4">
            {CATEGORY_ORDER.filter((category) => grouped.has(category)).map((category) => {
              const meta = CATEGORIES[category]
              const Icon = meta?.icon ?? Boxes
              return (
                <div key={category}>
                  <div className="flex items-center gap-1.5 mb-1.5 px-1">
                    <Icon className={clsx('w-3.5 h-3.5', meta?.tone)} />
                    <span className="text-[10px] font-semibold uppercase tracking-widest text-ink-dim">
                      {category}
                    </span>
                  </div>
                  <p className="text-[10px] text-ink-faint px-1 mb-2">{meta?.blurb}</p>
                  <div className="space-y-1">
                    {grouped.get(category)!.map((query) => (
                      <button
                        key={query.id}
                        type="button"
                        onClick={() => select(query)}
                        className={clsx(
                          'w-full text-left px-3 py-2 rounded-lg border transition-all',
                          selected === query.id
                            ? 'bg-signal/10 border-signal/40 text-signal-bright'
                            : 'bg-deep-raise/50 border-transparent text-ink hover:bg-deep-raise hover:border-deep-edge',
                        )}
                      >
                        <span className="block text-[13px] font-medium leading-tight">
                          {query.name}
                        </span>
                        <span className="block text-[11px] text-ink-faint leading-snug mt-1">
                          {query.description}
                        </span>
                      </button>
                    ))}
                  </div>
                </div>
              )
            })}
          </div>
        </aside>

        {/* ------------------------------------------------ Editor + results */}
        <div className="space-y-4 min-w-0">
          <section className="panel">
            <div className="panel-head justify-between">
              <span className="panel-title">
                {activeQuery ? activeQuery.name : 'Cypher'}
              </span>
              <span className="text-[11px] font-mono text-ink-faint">read-only</span>
            </div>
            <form onSubmit={runEditor} className="p-4 space-y-3">
              <textarea
                value={cypher}
                onChange={(event) => setCypher(event.target.value)}
                placeholder="MATCH (f:File)-[:USES]->(s:MessagingSystem) RETURN s.name, count(f) ORDER BY count(f) DESC"
                spellCheck={false}
                className="w-full h-44 font-mono text-xs leading-relaxed resize-y"
              />
              <div className="flex items-center justify-between gap-3 flex-wrap">
                <p className="text-[11px] text-ink-faint">
                  Pick a question on the left, then edit its Cypher here to make it yours.
                </p>
                <button type="submit" disabled={busy || !cypher.trim()} className="btn btn-primary">
                  {busy ? (
                    <>
                      <Loader2 className="w-4 h-4 animate-spin" />
                      Running…
                    </>
                  ) : (
                    <>
                      <Play className="w-4 h-4" />
                      Run
                    </>
                  )}
                </button>
              </div>
            </form>
          </section>

          {result ? (
            <section className="panel">
              <div className="panel-head">
                <span className="panel-title">Results</span>
              </div>
              <div className="p-4">
                <ResultsTable data={result} onOpenFile={setViewing} />
              </div>
            </section>
          ) : (
            <GettingStarted />
          )}
        </div>
      </div>

      {viewing && <FileViewerModal filePath={viewing} onClose={() => setViewing(null)} />}
    </div>
  )
}

function GettingStarted() {
  return (
    <section className="panel p-5">
      <h3 className="text-sm font-semibold text-ink-bright mb-3">The graph, briefly</h3>
      <pre className="text-[11px] font-mono text-ink-dim bg-deep-void border border-deep-edge rounded-lg p-4 overflow-x-auto leading-relaxed">
{`(:File)-[:DEFINES {confidence, topEvidence}]->(:MessagingSystem)
(:File)-[:USES    {confidence, viaWrapper}  ]->(:MessagingSystem)
(:File)-[:DECLARES]->(:Wrapper)-[:WRAPS]->(:MessagingSystem)
(:File)-[:USES_WRAPPER {callCount}]->(:Wrapper)
(:File)-[:REFERENCES]->(:Destination)-[:ON]->(:MessagingSystem)
(:File)-[:HAS_EVIDENCE]->(:Evidence)-[:ABOUT]->(:MessagingSystem)`}
      </pre>
      <p className="text-xs text-ink-dim mt-4">
        System ids:{' '}
        {['ACTIVEMQ', 'KAFKA', 'JBOSSMQ', 'RABBITMQ', 'IBMMQ', 'JMS_GENERIC', 'HOME_GROWN'].map(
          (id) => (
            <code key={id} className="code mr-1.5">
              {id}
            </code>
          ),
        )}
      </p>
      <p className="text-xs text-ink-faint mt-3 leading-relaxed">
        <strong className="text-ink-dim">viaWrapper</strong> is the property worth knowing:
        it marks a file that only reaches the broker through an in-house abstraction, and
        would therefore survive a broker swap untouched.
      </p>
    </section>
  )
}
