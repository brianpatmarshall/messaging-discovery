import { NavLink } from 'react-router-dom'
import { LayoutDashboard, Radar, TerminalSquare, Share2, FileText } from 'lucide-react'
import clsx from 'clsx'

const NAV = [
  { to: '/', icon: LayoutDashboard, label: 'Overview', hint: 'The estate at a glance', end: true },
  { to: '/scan', icon: Radar, label: 'Scan', hint: 'Sweep a codebase' },
  { to: '/query', icon: TerminalSquare, label: 'Queries', hint: 'Ask the graph' },
  { to: '/topology', icon: Share2, label: 'Topology', hint: 'See the wiring' },
  { to: '/report', icon: FileText, label: 'Report', hint: 'Hand to a developer' },
]

export default function Sidebar() {
  return (
    <aside className="w-56 shrink-0 border-r border-deep-edge bg-deep-base/60 flex flex-col">
      <nav className="flex-1 p-3 space-y-1">
        {NAV.map((item) => (
          <NavLink
            key={item.to}
            to={item.to}
            end={item.end}
            className={({ isActive }) =>
              clsx(
                'group relative flex items-start gap-3 px-3 py-2.5 rounded-lg transition-all',
                'border border-transparent',
                isActive
                  ? 'bg-signal/10 border-signal/30 text-signal-bright'
                  : 'text-ink-dim hover:bg-deep-raise hover:text-ink-bright',
              )
            }
          >
            {({ isActive }) => (
              <>
                {/* Active marker rail, so the current page is obvious at a glance. */}
                {isActive && (
                  <span className="absolute left-0 top-2 bottom-2 w-0.5 rounded-full bg-signal" />
                )}
                <item.icon className="w-[18px] h-[18px] mt-0.5 shrink-0" />
                <span className="min-w-0">
                  <span className="block text-sm font-medium leading-tight">{item.label}</span>
                  <span className="block text-[11px] opacity-60 leading-tight mt-0.5">
                    {item.hint}
                  </span>
                </span>
              </>
            )}
          </NavLink>
        ))}
      </nav>

      <div className="p-3 border-t border-deep-edge">
        <a
          href="/swagger-ui.html"
          target="_blank"
          rel="noreferrer"
          className="block text-[11px] font-mono text-ink-faint hover:text-signal transition-colors"
        >
          API docs ↗
        </a>
        <p className="text-[10px] font-mono text-ink-faint/70 mt-1">v1.0.0 · Signal Ops</p>
      </div>
    </aside>
  )
}
