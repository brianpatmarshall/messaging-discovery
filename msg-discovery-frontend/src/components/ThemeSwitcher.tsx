import { useEffect, useRef, useState } from 'react'
import { Check, Palette } from 'lucide-react'
import clsx from 'clsx'
import { useTheme } from '../theme/ThemeProvider'
import { THEMES } from '../theme/themes'

/**
 * Theme picker for the header.
 *
 * <p>A menu rather than a cycle button: with three themes a single toggle would make
 * "go back to the one I had" a guessing game, and the swatches let people recognise a
 * theme instead of having to remember its name.
 */
export default function ThemeSwitcher() {
  const { theme, meta, setTheme } = useTheme()
  const [open, setOpen] = useState(false)
  const containerRef = useRef<HTMLDivElement>(null)

  // Close on outside click and on Escape - both are expected of a menu, and their
  // absence is the kind of thing that makes a UI feel unfinished.
  useEffect(() => {
    if (!open) return

    const onPointerDown = (event: MouseEvent) => {
      if (!containerRef.current?.contains(event.target as Node)) {
        setOpen(false)
      }
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpen(false)
    }

    document.addEventListener('mousedown', onPointerDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onPointerDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [open])

  return (
    <div ref={containerRef} className="relative">
      <button
        type="button"
        onClick={() => setOpen((previous) => !previous)}
        aria-haspopup="menu"
        aria-expanded={open}
        title={`Theme: ${meta.name}`}
        className={clsx(
          'flex items-center gap-2 px-2.5 py-1.5 rounded-lg border transition-colors',
          open
            ? 'border-signal/50 bg-signal/10 text-signal-bright'
            : 'border-deep-edge text-ink-dim hover:text-ink-bright hover:border-ink-faint',
        )}
      >
        <Palette className="w-4 h-4" />
        <span className="flex gap-1">
          {meta.swatch.map((colour) => (
            <span
              key={colour}
              className="w-2 h-2 rounded-full ring-1 ring-black/20"
              style={{ backgroundColor: colour }}
            />
          ))}
        </span>
      </button>

      {open && (
        <div
          role="menu"
          className="absolute right-0 top-full mt-2 w-72 panel p-1.5 z-50 animate-rise-in"
        >
          <p className="px-2.5 pt-1.5 pb-2 text-[10px] uppercase tracking-widest text-ink-faint">
            Theme
          </p>
          {THEMES.map((entry) => {
            const active = entry.id === theme
            return (
              <button
                key={entry.id}
                type="button"
                role="menuitemradio"
                aria-checked={active}
                onClick={() => {
                  setTheme(entry.id)
                  setOpen(false)
                }}
                className={clsx(
                  'w-full flex items-start gap-3 px-2.5 py-2 rounded-lg text-left transition-colors',
                  active
                    ? 'bg-signal/10 text-signal-bright'
                    : 'text-ink hover:bg-deep-raise hover:text-ink-bright',
                )}
              >
                <span className="flex gap-1 mt-1 shrink-0">
                  {entry.swatch.map((colour) => (
                    <span
                      key={colour}
                      className="w-2.5 h-2.5 rounded-full ring-1 ring-black/20"
                      style={{ backgroundColor: colour }}
                    />
                  ))}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block text-[13px] font-medium leading-tight">{entry.name}</span>
                  <span className="block text-[11px] text-ink-faint leading-snug mt-0.5">
                    {entry.description}
                  </span>
                </span>
                {active && <Check className="w-4 h-4 shrink-0 mt-0.5" />}
              </button>
            )
          })}
        </div>
      )}
    </div>
  )
}
