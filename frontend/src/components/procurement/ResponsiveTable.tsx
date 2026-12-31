import type { ReactNode } from 'react'
import { TableCard } from '../ui'

export interface Column<T> { label: string; render: (row: T) => ReactNode }

/** A table from 640px up, stacked cards below it. */
export default function ResponsiveTable<T>({ columns, rows, rowKey }: {
  columns: Column<T>[]; rows: T[]; rowKey: (row: T) => string
}) {
  return (
    <>
      <div className="hidden sm:block">
        <TableCard>
          <thead><tr>{columns.map((c) => <th key={c.label}>{c.label}</th>)}</tr></thead>
          <tbody>{rows.map((row) => <tr key={rowKey(row)}>{columns.map((c) => <td key={c.label}>{c.render(row)}</td>)}</tr>)}</tbody>
        </TableCard>
      </div>
      <div className="space-y-3 sm:hidden">
        {rows.map((row) => (
          <dl key={rowKey(row)} className="card grid grid-cols-2 gap-x-3 gap-y-1 p-3 text-sm">
            {columns.map((c) => <div key={c.label}><dt className="muted text-xs">{c.label}</dt><dd>{c.render(row)}</dd></div>)}
          </dl>
        ))}
      </div>
    </>
  )
}
