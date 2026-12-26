export type CsvRow = Record<string, string | number | null>

function escapeCell(value: string | number | null | undefined): string {
  if (value === null || value === undefined) return '""'
  if (typeof value === 'number') return Number.isFinite(value) ? String(value) : '""'
  const safe = /^[=+\-@\t\r]/.test(value) ? `'${value}` : value
  return `"${safe.replace(/"/g, '""')}"`
}

export function toCsv(rows: CsvRow[]): string {
  if (rows.length === 0) return ''
  const columns = Object.keys(rows[0])
  return [
    columns.map((key) => `"${key.replace(/"/g, '""')}"`).join(','),
    ...rows.map((row) => columns.map((key) => escapeCell(row[key])).join(',')),
  ].join('\r\n')
}

export function downloadCsv(filename: string, rows: CsvRow[]): void {
  if (rows.length === 0) return
  const csv = toCsv(rows)
  const url = URL.createObjectURL(new Blob([`\uFEFF${csv}`], { type: 'text/csv;charset=utf-8' }))
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = filename
  anchor.click()
  window.setTimeout(() => URL.revokeObjectURL(url), 0)
}
