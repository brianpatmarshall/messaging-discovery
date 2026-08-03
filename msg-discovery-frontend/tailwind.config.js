/** @type {import('tailwindcss').Config} */

/*
 * Every colour here resolves to a CSS custom property rather than a literal, which is
 * what makes themes possible: switching `data-theme` on <html> re-points all of them at
 * once, with no React re-render and no per-component branching.
 *
 * Variables hold space-separated RGB channels ("168 85 247") rather than hex, because
 * that is the form Tailwind's `<alpha-value>` placeholder needs. Keeping the channels
 * separate is what lets `bg-signal/20` and `border-signal/40` keep working across themes.
 *
 * Theme values live in src/index.css; see src/theme/themes.ts for the catalogue.
 */
const withAlpha = (variable) => `rgb(var(${variable}) / <alpha-value>)`

export default {
  content: ['./index.html', './src/**/*.{js,ts,jsx,tsx}'],
  theme: {
    extend: {
      colors: {
        // Surfaces, darkest to lightest in a dark theme; inverted in a light one.
        deep: {
          void:  withAlpha('--void'),
          base:  withAlpha('--base'),
          panel: withAlpha('--panel'),
          raise: withAlpha('--raise'),
          edge:  withAlpha('--edge'),
        },
        // Primary interface accent.
        signal: {
          DEFAULT: withAlpha('--signal'),
          bright:  withAlpha('--signal-bright'),
          dim:     withAlpha('--signal-dim'),
        },
        /*
         * Per-system accents. Each messaging system owns one slot for the life of a
         * theme, so a badge, a bar and a graph node always agree. The hue behind a slot
         * shifts between themes - Kafka is violet under Signal Ops and heather under
         * British Racing Green - but never within one.
         */
        sys: {
          amber:  withAlpha('--sys-amber'),   // ActiveMQ
          violet: withAlpha('--sys-violet'),  // Kafka
          ember:  withAlpha('--sys-ember'),   // JBossMQ
          coral:  withAlpha('--sys-coral'),   // RabbitMQ
          sky:    withAlpha('--sys-sky'),     // IBM MQ
          steel:  withAlpha('--sys-steel'),   // Generic JMS
          lime:   withAlpha('--sys-lime'),    // Home-Grown
        },
        ink: {
          bright:  withAlpha('--ink-bright'),
          DEFAULT: withAlpha('--ink'),
          dim:     withAlpha('--ink-dim'),
          faint:   withAlpha('--ink-faint'),
        },
        ok:   withAlpha('--ok'),
        warn: withAlpha('--warn'),
        bad:  withAlpha('--bad'),
      },
      /*
       * Tailwind's preflight defaults every border to #e5e7eb - a light grey that looks
       * fine on white and obviously wrong on a dark theme. Re-pointing the default at the
       * edge token means an element that says `border` without a colour still tracks the
       * active theme instead of drawing a pale line across a dark panel.
       */
      borderColor: {
        DEFAULT: withAlpha('--edge'),
      },
      fontFamily: {
        // Themes may override --font-display to change the app's character entirely.
        display: ['var(--font-display)', 'Inter', 'system-ui', 'sans-serif'],
        mono: ['var(--font-mono)', 'JetBrains Mono', 'Consolas', 'monospace'],
      },
      boxShadow: {
        glow:        'var(--shadow-glow)',
        'glow-soft': 'var(--shadow-glow-soft)',
        panel:       'var(--shadow-panel)',
      },
      backgroundImage: {
        // Faint grid behind the app shell - an ops console, not a spreadsheet.
        grid:
          'linear-gradient(rgb(var(--grid-line) / var(--grid-alpha)) 1px, transparent 1px), ' +
          'linear-gradient(90deg, rgb(var(--grid-line) / var(--grid-alpha)) 1px, transparent 1px)',
      },
      backgroundSize: {
        grid: '32px 32px',
      },
      animation: {
        'pulse-slow': 'pulse 2.6s cubic-bezier(0.4, 0, 0.6, 1) infinite',
        'rise-in': 'rise-in 0.28s ease-out both',
        sweep: 'sweep 1.6s ease-in-out infinite',
      },
      keyframes: {
        'rise-in': {
          '0%':   { opacity: '0', transform: 'translateY(6px)' },
          '100%': { opacity: '1', transform: 'translateY(0)' },
        },
        sweep: {
          '0%':   { transform: 'translateX(-100%)' },
          '100%': { transform: 'translateX(300%)' },
        },
      },
    },
  },
  plugins: [],
}
