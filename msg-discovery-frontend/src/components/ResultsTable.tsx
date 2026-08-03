import { useMemo, useState } from 'react'
import { ArrowUpDown, Download, FileCode2, Search } from 'lucide-react'
import clsx from 'clsx'
import type { QueryResponse } from '../types'
import { confidenceTone, paletteForName } from '../theme/systemColors'

interface Props {
  data: QueryResponse
  onOpenFile?: (path: string) => void
}

/*
 * Columns whose values name a messaging system, so the cell can be rendered as a coloured
 * badge. Keeping the list here rather than inferring from the value avoids badging a
 * column that merely happens to contain the word "Kafka".
 */
const SYSTEM_COLUMNS = new Set([
  'system', 'hiddenSystem', 'declaredSystem', 'systems', 'wraps', 'onlyViaWrapper',
])

/** Columns that are file names and should open the viewer when clicked. */
const FILE_COLUMNS = new Set(['file', 'fileName', 'buildFile'])

/** Columns rendered as a confidence pill rather than a bare number. */
const CONFIDENCE_COLUMNS = new Set(['confidence'])

/**
 * Renders any query result.
 *
 * <p>Shape is not known ahead of time - a user's own Cypher can return anything - so the
 * table reads its columns from the response and decorates only the ones it recognises by
 * name. Everything else falls back to plain text, which means an unfamiliar query still
 * renders correctly rather than not at all.
 */
export default function ResultsTable({ data, onOpenFile }: Props) {
  const [filter, setFilter] = useState('')
  const [sortColumn, setSortColumn] = useState<string | null>(null)
  const [sortAsc, setSortAsc] = useState(true)

  const allColumns = data.columns ?? []
  // filePath rides along so cells can be clickable, but it is far too long to show.
  const columns = allColumns.filter((column) => column !== 'filePath')
  const hasFilePath = allColumns.includes('filePath')

  const rows = useMemo(() => {
    let result = data.rows ?? []

    if (filter.trim()) {
      const needle = filter.toLowerCase()
      result = result.filter((row) =>
        columns.some((column) => format(row[column]).toLowerCase().includes(needle)),
      )
    }

    if (sortColumn) {
      result = [...result].sort((a, b) => {
        const left = a[sortColumn]
        const right = b[sortColumn]
        // Numbers sort numerically, everything else lexically - a string compare would
        // put 10 before 9 in every count column on the page.
        const comparison =
          typeof left === 'number' && typeof right === 'number'
            ? left - right
            : format(left).localeCompare(format(right))
        return sortAsc ? comparison : -comparison
      })
    }

    return result
  }, [data.rows, filter, sortColumn, sortAsc, columns])

  if (!data.success) {
    return (
      <div className="rounded-lg border border-bad/40 bg-bad/10 px-4 py-3">
        <p className="text-bad text-sm font-medium">Query failed</p>
        <p className="text-ink-dim text-xs font-mono mt-1 break-words">{data.error}</p>
      </div>
    )
  }

  if (!data.rows?.length) {
    return (
      <div className="rounded-lg border border-deep-edge bg-deep-raise/50 px-4 py-8 text-center">
        <p className="text-ink-dim text-sm">No rows returned.</p>
        <p className="text-ink-faint text-xs mt-1">
          Nothing matched — which for some queries is the good answer.
        </p>
      </div>
    )
  }

  const toggleSort = (column: string) => {
    if (sortColumn === column) {
      setSortAsc(!sortAsc)
    } else {
      setSortColumn(column)
      setSortAsc(true)
    }
  }

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-3 flex-wrap">
        <div className="relative flex-1 min-w-[180px]">
          <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-ink-faint" />
          <input
            type="search"
            value={filter}
            onChange={(event) => setFilter(event.target.value)}
            placeholder="Filter rows…"
            className="w-full pl-9 text-sm"
          />
        </div>
        <span className="text-xs font-mono text-ink-dim tabular-nums">
          {rows.length.toLocaleString()}
          {rows.length !== (data.rowCount ?? 0) && ` / ${data.rowCount?.toLocaleString()}`} rows
          {data.executionTimeMillis !== undefined && ` · ${data.executionTimeMillis} ms`}
        </span>
        <button
          type="button"
          onClick={() => downloadCsv(columns, rows)}
          className="btn btn-ghost !py-1.5 !px-3"
          title="Download as CSV"
        >
          <Download className="w-3.5 h-3.5" />
          CSV
        </button>
      </div>

      {/* The backend sets `error` alongside success=true when it truncated the result. */}
      {data.error && (
        <p className="text-xs text-warn font-mono">{data.error}</p>
      )}

      <div className="overflow-auto max-h-[62vh] rounded-lg border border-deep-edge">
        <table className="data-table">
          <thead>
            <tr>
              {columns.map((column) => (
                <th key={column}>
                  <button
                    type="button"
                    onClick={() => toggleSort(column)}
                    className="inline-flex items-center gap-1 hover:text-ink-bright transition-colors"
                  >
                    {column}
                    <ArrowUpDown
                      className={clsx(
                        'w-3 h-3',
                        sortColumn === column ? 'text-signal' : 'opacity-30',
                      )}
                    />
                  </button>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row, index) => (
              <tr key={index}>
                {columns.map((column) => (
                  <td key={column}>
                    <Cell
                      column={column}
                      value={row[column]}
                      filePath={hasFilePath ? String(row.filePath ?? '') : ''}
                      onOpenFile={onOpenFile}
                    />
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

function Cell({
  column,
  value,
  filePath,
  onOpenFile,
}: {
  column: string
  value: unknown
  filePath: string
  onOpenFile?: (path: string) => void
}) {
  if (value === null || value === undefined || value === '') {
    return <span className="text-ink-faint">—</span>
  }

  if (SYSTEM_COLUMNS.has(column)) {
    const names = Array.isArray(value) ? value.map(String) : [String(value)]
    // A count column like onlyViaWrapper shares a name with a system column; a numeric
    // value means it is the count, so render it plainly.
    if (typeof value === 'number') {
      return <span className="tabular-nums text-ink-bright">{value}</span>
    }
    return (
      <span className="flex flex-wrap gap-1">
        {names.map((name) => {
          const tone = paletteForName(name)
          return (
            <span key={name} className={clsx('badge', tone.text, tone.border, tone.bgSoft)}>
              {name}
            </span>
          )
        })}
      </span>
    )
  }

  if (CONFIDENCE_COLUMNS.has(column) && typeof value === 'number') {
    const tone = confidenceTone(value)
    return (
      <span className={clsx('badge tabular-nums', tone.className)}>
        {value} {tone.label}
      </span>
    )
  }

  if (FILE_COLUMNS.has(column) && filePath && onOpenFile) {
    return (
      <button
        type="button"
        onClick={() => onOpenFile(filePath)}
        className="inline-flex items-center gap-1.5 text-signal hover:text-signal-bright hover:underline"
        title={filePath}
      >
        <FileCode2 className="w-3.5 h-3.5 shrink-0" />
        {format(value)}
      </button>
    )
  }

  if (Array.isArray(value)) {
    return (
      <span className="flex flex-wrap gap-1">
        {value.map((entry, index) => (
          <span key={index} className="badge border-deep-edge bg-deep-raise text-ink-dim">
            {format(entry)}
          </span>
        ))}
      </span>
    )
  }

  if (typeof value === 'number') {
    return <span className="tabular-nums text-ink-bright">{value.toLocaleString()}</span>
  }

  const text = format(value)
  return (
    <span className={clsx(text.length > 90 && 'block max-w-lg break-words')} title={text}>
      {text}
    </span>
  )
}

function format(value: unknown): string {
  if (value === null || value === undefined) return ''
  if (Array.isArray(value)) return value.map(format).join(', ')
  if (typeof value === 'object') return JSON.stringify(value)
  return String(value)
}

/** Client-side export: the data is already here, so a round trip would be wasted. */
function downloadCsv(columns: string[], rows: Record<string, unknown>[]) {
  const escape = (value: unknown) => {
    const text = format(value)
    return /[",\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
  }
  const csv = [
    columns.join(','),
    ...rows.map((row) => columns.map((column) => escape(row[column])).join(',')),
  ].join('\n')

  const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = 'messaging-discovery.csv'
  link.click()
  URL.revokeObjectURL(url)
}
