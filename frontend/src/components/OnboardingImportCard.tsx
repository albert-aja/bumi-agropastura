import { useState } from 'react'
import { Download, Upload } from 'lucide-react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import {
  ONBOARDING_CSV_TEMPLATE,
  parseOnboardingCsv,
  type OnboardingParseResult,
} from '../lib/onboardingImport'
import { Badge, Button, Card, Notice } from './ui'

export default function OnboardingImportCard({
  farmId,
  locale,
  canImport,
  onImported,
}: {
  farmId: string
  locale: Locale
  canImport: boolean
  onImported: () => void
}) {
  const [preview, setPreview] = useState<OnboardingParseResult | null>(null)
  const [importing, setImporting] = useState(false)
  const [summary, setSummary] = useState('')
  const [err, setErr] = useState('')

  const downloadTemplate = () => {
    const blob = new Blob([ONBOARDING_CSV_TEMPLATE], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'bumi-onboarding-template.csv'
    a.click()
    URL.revokeObjectURL(url)
  }

  const handleFile = async (file: File | null) => {
    setSummary('')
    setErr('')
    if (!file) {
      setPreview(null)
      return
    }
    try {
      const [text, options] = await Promise.all([file.text(), api.setupOptions(farmId)])
      const soils = new Set(options.soils.map((s) => s.code.toLowerCase()))
      const existing = new Set(options.blocks.map((b) => `block:${b.code.toUpperCase()}`))
      setPreview(parseOnboardingCsv(text, farmId, soils, existing))
    } catch (e: unknown) {
      setErr(e instanceof Error ? e.message : String(e))
    }
  }

  const runImport = async () => {
    if (!preview) return
    setImporting(true)
    setErr('')
    setSummary('')
    try {
      const options = await api.setupOptions(farmId)
      const soilByCode = new Map(options.soils.map((s) => [s.code.toLowerCase(), s.versionId]))
      const blockByCode = new Map(options.blocks.map((b) => [b.code.toUpperCase(), b.id]))
      let created = 0
      let failed = 0

      for (const row of preview.rows) {
        if (row.errors.length > 0) continue
        try {
          if (row.kind === 'block') {
            const res = await api.createBlock(
              farmId,
              { code: row.code, name: row.name, areaM2: row.areaM2 ?? undefined },
              row.idempotencyKey,
            )
            blockByCode.set(row.code.toUpperCase(), res.id)
          } else {
            const soilId = soilByCode.get(row.soilCode.toLowerCase())
            if (!soilId) {
              failed += 1
              continue
            }
            const blockId = row.blockCode ? blockByCode.get(row.blockCode.toUpperCase()) : undefined
            await api.createZone(
              farmId,
              {
                code: row.code,
                name: row.name,
                blockId,
                soilProfileVersionId: soilId,
                areaM2: row.areaM2 ?? undefined,
              },
              row.idempotencyKey,
            )
          }
          created += 1
        } catch {
          failed += 1
        }
      }
      setSummary(t(locale, 'bulkImport.result', { created, failed }))
      onImported()
    } catch (e: unknown) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setImporting(false)
    }
  }

  return (
    <Card>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <div>
          <h3 className="m-0">{t(locale, 'bulkImport.heading')}</h3>
          <p className="muted m-0">{t(locale, 'bulkImport.help')}</p>
        </div>
        <Button type="button" variant="secondary" icon={Download} onClick={downloadTemplate}>
          {t(locale, 'bulkImport.template')}
        </Button>
      </div>
      {canImport && (
        <div className="mb-3 flex flex-wrap items-center gap-3">
          <input
            type="file"
            accept=".csv,text/csv"
            aria-label={t(locale, 'bulkImport.chooseFile')}
            onChange={(e) => void handleFile(e.target.files?.[0] ?? null)}
          />
          {preview && preview.validCount > 0 && (
            <Button type="button" variant="primary" icon={Upload} disabled={importing} onClick={() => void runImport()}>
              {importing ? t(locale, 'common.loading') : t(locale, 'bulkImport.confirm', { count: preview.validCount })}
            </Button>
          )}
        </div>
      )}
      {err && <Notice tone="error">{err}</Notice>}
      {summary && <p role="status" className="my-2"><Badge tone="OK">{summary}</Badge></p>}
      {preview && (
        <div className="mt-2 overflow-x-auto">
          <p className="muted">
            {t(locale, 'bulkImport.previewSummary', { valid: preview.validCount, invalid: preview.errorCount })}
          </p>
          <table className="w-full text-sm">
            <thead>
              <tr>
                <th>#</th>
                <th>{t(locale, 'bulkImport.colKind')}</th>
                <th>{t(locale, 'bulkImport.colCode')}</th>
                <th>{t(locale, 'bulkImport.colName')}</th>
                <th>{t(locale, 'bulkImport.colArea')}</th>
                <th>{t(locale, 'bulkImport.colStatus')}</th>
              </tr>
            </thead>
            <tbody>
              {preview.rows.map((row) => (
                <tr key={row.rowNumber}>
                  <td>{row.rowNumber}</td>
                  <td>{row.kind}</td>
                  <td>{row.code || '—'}</td>
                  <td>{row.name || '—'}</td>
                  <td>{row.areaM2 ?? '—'}</td>
                  <td>
                    {row.errors.length === 0 ? (
                      <Badge tone="OK">{t(locale, 'bulkImport.valid')}</Badge>
                    ) : (
                      <Badge tone="CRITICAL">{row.errors.join(', ')}</Badge>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  )
}
