import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import {
  DEFAULT_THEME,
  isThemeId,
  THEME_STORAGE_KEY,
  themeMeta,
  type ThemeId,
  type ThemeMeta,
} from './themes'

interface ThemeContextValue {
  theme: ThemeId
  meta: ThemeMeta
  setTheme: (theme: ThemeId) => void
}

const ThemeContext = createContext<ThemeContextValue | null>(null)

/**
 * Reads the stored preference before first paint.
 *
 * <p>Run as the useState initialiser rather than in an effect, so the correct theme is on
 * the first render. Doing it in an effect would paint the default first and then swap,
 * which is the flash of wrong theme every themed app gets wrong at least once.
 *
 * <p>localStorage throws in private-mode Safari and when cookies are blocked, so this is
 * guarded - a browser that will not remember the preference should still show the app.
 */
function readStoredTheme(): ThemeId {
  try {
    const stored = window.localStorage.getItem(THEME_STORAGE_KEY)
    if (isThemeId(stored)) {
      return stored
    }
    // No stored choice: follow the OS. Someone running a light desktop is telling us
    // something, and ignoring it means the app is the one bright window on the screen.
    if (window.matchMedia?.('(prefers-color-scheme: light)').matches) {
      return 'drafting-table'
    }
  } catch {
    /* Storage unavailable - fall through to the default. */
  }
  return DEFAULT_THEME
}

export function ThemeProvider({ children }: { children: React.ReactNode }) {
  const [theme, setThemeState] = useState<ThemeId>(readStoredTheme)

  // The attribute on <html> is what every custom property in index.css keys off.
  useEffect(() => {
    const root = document.documentElement
    root.dataset.theme = theme
    // Tells the browser to render native widgets - scrollbars, form controls, the
    // caret - to match, which is easy to forget and looks broken in a light theme.
    root.style.colorScheme = themeMeta(theme).scheme
  }, [theme])

  const setTheme = useCallback((next: ThemeId) => {
    setThemeState(next)
    try {
      window.localStorage.setItem(THEME_STORAGE_KEY, next)
    } catch {
      /* Preference just will not persist; the switch still works for this session. */
    }
  }, [])

  const value = useMemo(
    () => ({ theme, meta: themeMeta(theme), setTheme }),
    [theme, setTheme],
  )

  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>
}

export function useTheme(): ThemeContextValue {
  const context = useContext(ThemeContext)
  if (!context) {
    throw new Error('useTheme must be used inside a ThemeProvider')
  }
  return context
}
