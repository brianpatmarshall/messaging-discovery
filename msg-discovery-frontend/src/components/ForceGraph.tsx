import { useEffect, useMemo, useRef, useState } from 'react'
import clsx from 'clsx'
import { palette } from '../theme/systemColors'
import type { TopologyEdge, TopologyNode } from '../types'

interface Props {
  nodes: TopologyNode[]
  edges: TopologyEdge[]
  onSelect?: (node: TopologyNode | null) => void
  selectedId?: string | null
}

interface Simulated {
  id: string
  x: number
  y: number
  vx: number
  vy: number
  radius: number
  node: TopologyNode
}

const WIDTH = 1000
const HEIGHT = 620

/*
 * A small force-directed layout, written by hand rather than pulled from d3.
 *
 * The graph here is deliberately small - systems, wrappers and modules, rarely more than
 * a hundred nodes - and this needs three forces: repulsion, spring, and a pull to centre.
 * That is about sixty lines. Adding d3-force to get them would mean a dependency an order
 * of magnitude larger than the code it replaces, plus its own render loop to integrate.
 *
 * The simulation runs to a fixed iteration count on mount rather than animating forever.
 * A layout that never settles is distracting to read, and these graphs converge quickly.
 */
/*
 * Edge colours as Tailwind classes rather than attributes, so they follow the active
 * theme. WRAPS and VIA_WRAPPER share the wrapper accent because they are two views of the
 * same fact: something in-house sits between this module and the broker.
 */
const EDGE_STROKE: Record<string, string> = {
  WRAPS: 'stroke-sys-lime',
  VIA_WRAPPER: 'stroke-sys-lime',
  DEFINES: 'stroke-signal',
  USES: 'stroke-ink-faint',
}

const ITERATIONS = 320
const REPULSION = 9000
const SPRING = 0.012
const SPRING_LENGTH = 150
const CENTER_PULL = 0.006
const DAMPING = 0.85

export default function ForceGraph({ nodes, edges, onSelect, selectedId }: Props) {
  const [layout, setLayout] = useState<Simulated[]>([])
  const [hovered, setHovered] = useState<string | null>(null)
  const svgRef = useRef<SVGSVGElement>(null)

  const positions = useMemo(() => {
    if (nodes.length === 0) return []

    // Seed on a circle, grouped by type. Starting from a deterministic ring rather than
    // random positions means the same graph lays out the same way every time - a diagram
    // that rearranges itself on every visit is much harder to build a mental model of.
    const typeOrder: Record<string, number> = { SYSTEM: 0, WRAPPER: 1, MODULE: 2 }
    const sorted = [...nodes].sort(
      (a, b) => (typeOrder[a.type] ?? 3) - (typeOrder[b.type] ?? 3) || a.id.localeCompare(b.id),
    )

    const simulated: Simulated[] = sorted.map((node, index) => {
      const angle = (index / sorted.length) * Math.PI * 2
      // Systems start near the middle, modules on the outside: that is the shape the
      // forces would find anyway, so seeding it saves iterations and looks intentional.
      const ring = node.type === 'SYSTEM' ? 110 : node.type === 'WRAPPER' ? 210 : 290
      return {
        id: node.id,
        x: WIDTH / 2 + Math.cos(angle) * ring,
        y: HEIGHT / 2 + Math.sin(angle) * ring,
        vx: 0,
        vy: 0,
        radius: radiusFor(node),
        node,
      }
    })

    const byId = new Map(simulated.map((entry) => [entry.id, entry]))
    // Drop edges pointing at nodes we do not have, so a partial response cannot NaN the sim.
    const links = edges
      .map((edge) => ({ source: byId.get(edge.source), target: byId.get(edge.target) }))
      .filter((link): link is { source: Simulated; target: Simulated } =>
        Boolean(link.source && link.target))

    for (let step = 0; step < ITERATIONS; step++) {
      // Repulsion: every node pushes every other away.
      for (let i = 0; i < simulated.length; i++) {
        for (let j = i + 1; j < simulated.length; j++) {
          const a = simulated[i]
          const b = simulated[j]
          let dx = b.x - a.x
          let dy = b.y - a.y
          let distanceSquared = dx * dx + dy * dy
          if (distanceSquared < 1) {
            // Perfectly coincident nodes would divide by zero; nudge them apart.
            dx = (i - j) * 0.5 || 0.5
            dy = 0.5
            distanceSquared = dx * dx + dy * dy
          }
          const distance = Math.sqrt(distanceSquared)
          const force = REPULSION / distanceSquared
          const fx = (dx / distance) * force
          const fy = (dy / distance) * force
          a.vx -= fx
          a.vy -= fy
          b.vx += fx
          b.vy += fy
        }
      }

      // Springs: connected nodes pull together toward a rest length.
      for (const link of links) {
        const dx = link.target.x - link.source.x
        const dy = link.target.y - link.source.y
        const distance = Math.sqrt(dx * dx + dy * dy) || 1
        const force = (distance - SPRING_LENGTH) * SPRING
        const fx = (dx / distance) * force
        const fy = (dy / distance) * force
        link.source.vx += fx
        link.source.vy += fy
        link.target.vx -= fx
        link.target.vy -= fy
      }

      // Gentle pull to centre keeps disconnected nodes from drifting off-canvas.
      for (const entry of simulated) {
        entry.vx += (WIDTH / 2 - entry.x) * CENTER_PULL
        entry.vy += (HEIGHT / 2 - entry.y) * CENTER_PULL

        entry.vx *= DAMPING
        entry.vy *= DAMPING
        entry.x += entry.vx
        entry.y += entry.vy

        // Keep everything inside the viewBox so nothing is clipped.
        const margin = entry.radius + 12
        entry.x = Math.max(margin, Math.min(WIDTH - margin, entry.x))
        entry.y = Math.max(margin, Math.min(HEIGHT - margin, entry.y))
      }
    }

    return simulated
  }, [nodes, edges])

  useEffect(() => setLayout(positions), [positions])

  const byId = useMemo(
    () => new Map(layout.map((entry) => [entry.id, entry])),
    [layout],
  )

  // Anything touching the hovered/selected node stays lit; the rest dims back.
  const focusId = hovered ?? selectedId ?? null
  const connected = useMemo(() => {
    if (!focusId) return null
    const ids = new Set<string>([focusId])
    edges.forEach((edge) => {
      if (edge.source === focusId) ids.add(edge.target)
      if (edge.target === focusId) ids.add(edge.source)
    })
    return ids
  }, [focusId, edges])

  if (layout.length === 0) {
    return (
      <div className="flex items-center justify-center h-96 text-sm text-ink-faint">
        Nothing to draw yet — run a scan first.
      </div>
    )
  }

  return (
    <svg
      ref={svgRef}
      viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
      className="w-full h-auto select-none"
      onClick={() => onSelect?.(null)}
    >
      <defs>
        <marker
          id="arrow"
          viewBox="0 0 10 10"
          refX="9"
          refY="5"
          markerWidth="5"
          markerHeight="5"
          orient="auto-start-reverse"
        >
          <path d="M 0 0 L 10 5 L 0 10 z" className="fill-ink-faint/60" />
        </marker>
      </defs>

      {/* Edges first so nodes paint over them. */}
      <g>
        {edges.map((edge, index) => {
          const source = byId.get(edge.source)
          const target = byId.get(edge.target)
          if (!source || !target) return null

          const lit = !connected || (connected.has(edge.source) && connected.has(edge.target))

          return (
            <line
              key={`${edge.source}-${edge.target}-${edge.kind}-${index}`}
              x1={source.x}
              y1={source.y}
              x2={target.x}
              y2={target.y}
              className={EDGE_STROKE[edge.kind] ?? 'stroke-ink-faint'}
              strokeWidth={Math.min(4, 0.8 + Math.log2(edge.weight + 1))}
              strokeOpacity={lit ? 0.5 : 0.08}
              // Dashes read as indirection: this dependency goes through something else.
              strokeDasharray={edge.kind === 'VIA_WRAPPER' ? '5 4' : undefined}
              markerEnd="url(#arrow)"
            />
          )
        })}
      </g>

      <g>
        {layout.map((entry) => {
          const { node } = entry
          const tone = palette(node.colorKey)
          const lit = !connected || connected.has(entry.id)
          const isSelected = selectedId === entry.id

          return (
            <g
              key={entry.id}
              transform={`translate(${entry.x},${entry.y})`}
              opacity={lit ? 1 : 0.2}
              className="cursor-pointer transition-opacity"
              onMouseEnter={() => setHovered(entry.id)}
              onMouseLeave={() => setHovered(null)}
              onClick={(event) => {
                event.stopPropagation()
                onSelect?.(node)
              }}
            >
              {isSelected && (
                <circle r={entry.radius + 7} className={tone.fill} opacity={0.18} />
              )}

              {/* Shape encodes type: systems are circles, wrappers diamonds, modules squares. */}
              {node.type === 'SYSTEM' ? (
                <circle
                  r={entry.radius}
                  className={clsx(tone.fill, tone.stroke)}
                  fillOpacity={0.85}
                  strokeWidth={2}
                />
              ) : node.type === 'WRAPPER' ? (
                <rect
                  x={-entry.radius}
                  y={-entry.radius}
                  width={entry.radius * 2}
                  height={entry.radius * 2}
                  transform="rotate(45)"
                  rx={3}
                  className="fill-sys-lime stroke-sys-lime"
                  fillOpacity={0.75}
                  strokeWidth={1.5}
                />
              ) : (
                <rect
                  x={-entry.radius}
                  y={-entry.radius * 0.72}
                  width={entry.radius * 2}
                  height={entry.radius * 1.44}
                  rx={4}
                  className="fill-deep-raise stroke-sys-steel"
                  strokeWidth={1.5}
                />
              )}

              <text
                y={entry.radius + 15}
                textAnchor="middle"
                className="fill-ink text-[11px] font-mono pointer-events-none"
              >
                {node.label.length > 22 ? `${node.label.slice(0, 21)}…` : node.label}
              </text>
            </g>
          )
        })}
      </g>
    </svg>
  )
}

/** Size by weight, but log-scaled and clamped so one huge module cannot swamp the canvas. */
function radiusFor(node: TopologyNode): number {
  const base = node.type === 'SYSTEM' ? 22 : node.type === 'WRAPPER' ? 14 : 16
  return Math.min(46, base + Math.log2(node.weight + 1) * 4)
}

/** Legend, exported so the page can place it outside the SVG. */
export function ForceGraphLegend() {
  return (
    <div className="flex flex-wrap items-center gap-x-5 gap-y-2 text-[11px] text-ink-dim">
      <span className="flex items-center gap-1.5">
        <span className="w-3 h-3 rounded-full bg-sys-violet" /> messaging system
      </span>
      <span className="flex items-center gap-1.5">
        <span className="w-2.5 h-2.5 bg-sys-lime rotate-45" /> in-house wrapper
      </span>
      <span className="flex items-center gap-1.5">
        <span className="w-3.5 h-2.5 rounded-sm border border-sys-steel bg-deep-raise" /> module
      </span>
      <span className="flex items-center gap-1.5">
        <svg width="26" height="6">
          <line x1="0" y1="3" x2="26" y2="3" className="stroke-signal" strokeWidth="2" />
        </svg>
        defines
      </span>
      <span className="flex items-center gap-1.5">
        <svg width="26" height="6">
          <line
            x1="0"
            y1="3"
            x2="26"
            y2="3"
            className="stroke-sys-lime"
            strokeWidth="2"
            strokeDasharray="5 4"
          />
        </svg>
        reaches via wrapper
      </span>
      <span className="flex items-center gap-1.5">
        <svg width="26" height="6">
          <line x1="0" y1="3" x2="26" y2="3" className="stroke-ink-faint" strokeWidth="2" />
        </svg>
        uses directly
      </span>
    </div>
  )
}
