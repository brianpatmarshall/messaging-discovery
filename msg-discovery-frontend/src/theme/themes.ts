/**
 * The theme catalogue.
 *
 * Each entry is metadata only - the actual colours live as custom properties in
 * index.css, keyed by the same id. Adding a theme means one block there and one entry
 * here; nothing else in the app needs to know it exists.
 *
 * The swatch hexes are duplicated from the CSS on purpose. They are only used to paint
 * the little preview dots in the picker, and reading them back out of the stylesheet at
 * runtime (getComputedStyle on a hidden element per theme) would be a lot of machinery
 * for three coloured circles.
 */

export const THEME_IDS = ['signal-ops', 'british-racing-green', 'drafting-table'] as const

export type ThemeId = (typeof THEME_IDS)[number]

export interface ThemeMeta {
  id: ThemeId
  name: string
  description: string
  /** Preview dots, in order: surface, primary accent, secondary accent. */
  swatch: [string, string, string]
  scheme: 'dark' | 'light'
}

export const THEMES: ThemeMeta[] = [
  {
    id: 'signal-ops',
    name: 'Signal Ops',
    description: 'Deep indigo, violet primary. The default.',
    swatch: ['#11111f', '#a855f7', '#7cf03d'],
    scheme: 'dark',
  },
  {
    id: 'british-racing-green',
    name: 'British Racing Green',
    description: 'Deep BRG with brass and cream.',
    swatch: ['#0a1f15', '#c8a951', '#9aca62'],
    scheme: 'dark',
  },
  {
    id: 'drafting-table',
    name: 'Drafting Table',
    description: 'Light. For projectors and bright rooms.',
    swatch: ['#ffffff', '#6d28d9', '#3a8a1e'],
    scheme: 'light',
  },
]

export const DEFAULT_THEME: ThemeId = 'signal-ops'

export const THEME_STORAGE_KEY = 'msg-discovery.theme'

/** Narrows an arbitrary string to a ThemeId, so a stale localStorage value cannot break boot. */
export function isThemeId(value: unknown): value is ThemeId {
  return typeof value === 'string' && (THEME_IDS as readonly string[]).includes(value)
}

export function themeMeta(id: ThemeId): ThemeMeta {
  return THEMES.find((theme) => theme.id === id) ?? THEMES[0]
}
