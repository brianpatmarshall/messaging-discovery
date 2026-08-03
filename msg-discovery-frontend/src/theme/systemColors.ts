import type { ColorKey } from '../types'

/*
 * One place that turns a system's colour key into concrete classes.
 *
 * Tailwind only emits classes it can see written out in the source, so `bg-sys-${key}`
 * would compile to nothing at all. Every combination therefore has to appear as a literal
 * string somewhere - and having them here, rather than scattered across a dozen
 * components, is what keeps a badge, a bar and a graph node the same colour.
 *
 * Nothing here is a hex value. Each class resolves through a CSS custom property, so a
 * theme switch repaints everything with no React involvement. That is also why SVG in
 * ForceGraph uses `fill-*` / `stroke-*` classes rather than colour attributes: a hex baked
 * into an attribute would keep the old theme's palette forever.
 */

export interface SystemPalette {
  text: string
  bg: string
  bgSoft: string
  border: string
  ring: string
  fill: string
  stroke: string
}

const PALETTES: Record<ColorKey, SystemPalette> = {
  amber: {
    text: 'text-sys-amber', bg: 'bg-sys-amber', bgSoft: 'bg-sys-amber/15',
    border: 'border-sys-amber/40', ring: 'ring-sys-amber/30',
    fill: 'fill-sys-amber', stroke: 'stroke-sys-amber',
  },
  violet: {
    text: 'text-sys-violet', bg: 'bg-sys-violet', bgSoft: 'bg-sys-violet/15',
    border: 'border-sys-violet/40', ring: 'ring-sys-violet/30',
    fill: 'fill-sys-violet', stroke: 'stroke-sys-violet',
  },
  ember: {
    text: 'text-sys-ember', bg: 'bg-sys-ember', bgSoft: 'bg-sys-ember/15',
    border: 'border-sys-ember/40', ring: 'ring-sys-ember/30',
    fill: 'fill-sys-ember', stroke: 'stroke-sys-ember',
  },
  coral: {
    text: 'text-sys-coral', bg: 'bg-sys-coral', bgSoft: 'bg-sys-coral/15',
    border: 'border-sys-coral/40', ring: 'ring-sys-coral/30',
    fill: 'fill-sys-coral', stroke: 'stroke-sys-coral',
  },
  sky: {
    text: 'text-sys-sky', bg: 'bg-sys-sky', bgSoft: 'bg-sys-sky/15',
    border: 'border-sys-sky/40', ring: 'ring-sys-sky/30',
    fill: 'fill-sys-sky', stroke: 'stroke-sys-sky',
  },
  steel: {
    text: 'text-sys-steel', bg: 'bg-sys-steel', bgSoft: 'bg-sys-steel/15',
    border: 'border-sys-steel/40', ring: 'ring-sys-steel/30',
    fill: 'fill-sys-steel', stroke: 'stroke-sys-steel',
  },
  lime: {
    text: 'text-sys-lime', bg: 'bg-sys-lime', bgSoft: 'bg-sys-lime/15',
    border: 'border-sys-lime/40', ring: 'ring-sys-lime/30',
    fill: 'fill-sys-lime', stroke: 'stroke-sys-lime',
  },
}

export function palette(colorKey?: string): SystemPalette {
  return PALETTES[colorKey as ColorKey] ?? PALETTES.steel
}

/**
 * Colour for a system named only by its display name - query results carry "ActiveMQ",
 * not the enum id or the colour key. Falling back to steel means an unrecognised name
 * renders in the neutral accent rather than breaking the table.
 */
const BY_NAME: Record<string, ColorKey> = {
  'ActiveMQ': 'amber',
  'Kafka': 'violet',
  'JBossMQ': 'ember',
  'RabbitMQ': 'coral',
  'IBM MQ': 'sky',
  'Generic JMS': 'steel',
  'Home-Grown': 'lime',
  // Enum ids too, since some endpoints return those instead.
  'ACTIVEMQ': 'amber',
  'KAFKA': 'violet',
  'JBOSSMQ': 'ember',
  'RABBITMQ': 'coral',
  'IBMMQ': 'sky',
  'JMS_GENERIC': 'steel',
  'HOME_GROWN': 'lime',
}

export function paletteForName(name?: string): SystemPalette {
  return palette(name ? BY_NAME[name] : undefined)
}

/** Confidence bands, applied consistently by the table, the cards and the review queue. */
export function confidenceTone(confidence: number): { label: string; className: string } {
  if (confidence >= 75) return { label: 'high', className: 'text-ok border-ok/40 bg-ok/10' }
  if (confidence >= 45) return { label: 'medium', className: 'text-warn border-warn/40 bg-warn/10' }
  return { label: 'low', className: 'text-bad border-bad/40 bg-bad/10' }
}
