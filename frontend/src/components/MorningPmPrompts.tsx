import { AlertTriangle, Wrench } from 'lucide-react'
import { t, type Locale } from '../i18n'
import { fmtNum } from '../lib/locale'
import type { MachineRiskItem } from '../types/api'
import { Badge, Card, EmptyState, SectionHeader, TableCard } from './ui'

/** Advisory preventive-maintenance prompts card for Morning round. */
export function MorningPmPrompts({
  locale,
  machines,
}: {
  locale: Locale
  machines: MachineRiskItem[]
}) {
  const flagged = machines.filter((m) => m.riskLevel === 'high' || m.currentlyDown)

  return (
    <Card className="mt-4 no-print">
      <SectionHeader
        title={t(locale, 'morning.pmTitle')}
        description={t(locale, 'morning.pmHint')}
      />
      {flagged.length === 0 ? (
        <EmptyState icon={Wrench}>{t(locale, 'morning.pmEmpty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'h6.farm')}</th>
              <th>{t(locale, 'morning.pmScore')}</th>
              <th>{t(locale, 'morning.pmLastMaint')}</th>
              <th>{t(locale, 'h6.reasons')}</th>
            </tr>
          </thead>
          <tbody>
            {flagged.map((m) => (
              <tr key={m.equipmentId}>
                <td>
                  <strong>{m.code}</strong> · {m.name}
                  {m.currentlyDown && (
                    <span className="ml-2">
                      <Badge tone="bad"><AlertTriangle size={12} aria-hidden="true" /> {t(locale, 'morning.pmDown')}</Badge>
                    </span>
                  )}
                </td>
                <td><Badge tone="warn">{m.riskScore}</Badge></td>
                <td>{m.daysSinceLastMaintenance == null ? '—' : fmtNum(m.daysSinceLastMaintenance, locale, 0)}</td>
                <td className="text-xs">{m.reasonCodes.join(', ') || '—'}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}
    </Card>
  )
}
