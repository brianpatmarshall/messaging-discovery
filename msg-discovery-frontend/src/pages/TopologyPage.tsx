import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { Filter, Share2 } from 'lucide-react'
import clsx from 'clsx'
import { getTopology } from '../services/api'
import ForceGraph, { ForceGraphLegend } from '../components/ForceGraph'
import { PageHeading } from './Dashboard'
import type { TopologyNode, TopologyNodeType } from '../types'

const TYPE_FILTERS: { type: TopologyNodeType; label: string }[] = [
  { type: 'SYSTEM', label: 'Systems' },
  { type: 'WRAPPER', label: 'Wrappers' },
  { type: 'MODULE', label: 'Modules' },
]

/**
 * The wiring diagram: which modules depend on which brokers, and what sits in between.
 *
 * <p>Nodes are modules rather than files on purpose. A node-link diagram of several
 * hundred files is a hairball; at module granularity the same data becomes the picture
 * people actually came for.
 */
export default function TopologyPage() {
  const { data, isLoading, isError } = useQuery({ queryKey: ['topology'], queryFn: getTopology })
  const [hidden, setHidden] = useState<Set<TopologyNodeType>>(new Set())
  const [selected, setSelected] = useState<TopologyNode | null>(null)

  const filtered = useMemo(() => {
    if (!data) return { nodes: [], edges: [] }
    const nodes = data.nodes.filter((node) => !hidden.has(node.type))
    const visible = new Set(nodes.map((node) => node.id))
    // Drop edges whose endpoints were filtered out, otherwise the graph draws lines
    // into empty space.
    const edges = data.edges.filter(
      (edge) => visible.has(edge.source) && visible.has(edge.target),
    )
    return { nodes, edges }
  }, [data, hidden])

  const toggle = (type: TopologyNodeType) => {
    setHidden((previous) => {
      const next = new Set(previous)
      if (next.has(type)) {
        next.delete(type)
      } else {
        next.add(type)
      }
      return next
    })
  }

  return (
    <div className="space-y-5 animate-rise-in">
      <PageHeading
        title="Topology"
        subtitle="Modules, the wrappers they call, and the brokers underneath"
      />

      <section className="panel overflow-hidden">
        <div className="panel-head justify-between flex-wrap gap-3">
          <span className="flex items-center gap-2">
            <Share2 className="w-4 h-4 text-signal" />
            <span className="panel-title">Dependency Graph</span>
          </span>
          <div className="flex items-center gap-2">
            <Filter className="w-3.5 h-3.5 text-ink-faint" />
            {TYPE_FILTERS.map(({ type, label }) => (
              <button
                key={type}
                type="button"
                onClick={() => toggle(type)}
                className={clsx(
                  'badge transition-colors',
                  hidden.has(type)
                    ? 'border-deep-edge bg-deep-raise text-ink-faint line-through'
                    : 'border-signal/40 bg-signal/10 text-signal-bright',
                )}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        <div className="p-4">
          {isLoading && <div className="rail" />}
          {isError && (
            <p className="text-sm text-bad py-12 text-center">Could not load the topology.</p>
          )}
          {data && (
            <>
              <ForceGraph
                nodes={filtered.nodes}
                edges={filtered.edges}
                selectedId={selected?.id ?? null}
                onSelect={setSelected}
              />
              <div className="mt-3 pt-3 border-t border-deep-edge">
                <ForceGraphLegend />
              </div>
            </>
          )}
        </div>
      </section>

      {selected && <Inspector node={selected} />}

      <p className="text-[11px] text-ink-faint">
        Hover a node to isolate its neighbours; click to inspect. Dashed green edges mark a
        dependency that runs through an in-house wrapper — those are the ones a broker swap
        would leave untouched.
      </p>
    </div>
  )
}

function Inspector({ node }: { node: TopologyNode }) {
  const kind =
    node.type === 'SYSTEM' ? 'Messaging system'
      : node.type === 'WRAPPER' ? 'In-house wrapper'
        : 'Build module'

  return (
    <section className="panel p-4 animate-rise-in">
      <div className="flex items-start justify-between gap-4 flex-wrap">
        <div>
          <p className="text-[10px] uppercase tracking-widest text-ink-faint">{kind}</p>
          <h3 className="font-display text-lg font-semibold text-ink-bright mt-0.5">
            {node.label}
          </h3>
          {node.detail && <p className="text-xs text-ink-dim mt-1">{node.detail}</p>}
        </div>
        <div className="flex items-center gap-4">
          <div className="text-right">
            <p className="font-mono text-xl text-signal-bright tabular-nums leading-none">
              {node.weight}
            </p>
            <p className="text-[10px] uppercase tracking-wider text-ink-faint mt-1">
              {node.type === 'MODULE' ? 'files' : 'dependent files'}
            </p>
          </div>
          <Link
            to={
              node.type === 'WRAPPER'
                ? '/query?q=wrapper-blast-radius'
                : node.type === 'SYSTEM'
                  ? '/query?q=consumer-files'
                  : '/query?q=systems-by-module'
            }
            className="btn btn-ghost"
          >
            Query this
          </Link>
        </div>
      </div>
    </section>
  )
}
