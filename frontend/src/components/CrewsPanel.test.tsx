import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { Crew, CrewWorker, EarningsSummary } from '../types/api'
import { CrewsView } from './CrewsPanel'

const crews: Crew[] = [{ id: 'c1', code: 'CRW-1', name: 'Harvest A', foremanName: 'Budi', active: true }]
const workers: CrewWorker[] = [
  {
    id: 'w1',
    crewId: 'c1',
    crewCode: 'CRW-1',
    code: 'W-1',
    name: 'Siti',
    workerKind: 'employee',
    contractorCompany: null,
    userId: null,
    payBasis: 'mixed',
    dailyRateIdr: 150000,
    currency: 'IDR',
    active: true,
  },
]
const earnings: EarningsSummary = {
  from: '2026-12-01',
  to: '2026-12-31',
  currency: 'IDR',
  workerCount: 2,
  incompleteCount: 1,
  knownTotalPayIdr: 475000,
  workers: [
    {
      workerId: 'w1',
      workerCode: 'W-1',
      workerName: 'Siti',
      workerKind: 'employee',
      contractorCompany: null,
      crewCode: 'CRW-1',
      payBasis: 'mixed',
      daysPresent: 1,
      halfDays: 1,
      daysAbsent: 0,
      daysLeave: 0,
      totalHours: 12,
      dailyPayIdr: 225000,
      pieceEntryCount: 1,
      piecePayIdr: 250000,
      totalPayIdr: 475000,
      incomplete: false,
      missingReasons: [],
    },
    {
      workerId: 'w2',
      workerCode: 'W-2',
      workerName: 'Joko',
      workerKind: 'contractor',
      contractorCompany: 'CV Mitra',
      crewCode: null,
      payBasis: 'daily',
      daysPresent: 1,
      halfDays: 0,
      daysAbsent: 0,
      daysLeave: 0,
      totalHours: 8,
      dailyPayIdr: null,
      pieceEntryCount: 0,
      piecePayIdr: 0,
      totalPayIdr: null,
      incomplete: true,
      missingReasons: ['MISSING_DAILY_RATE'],
    },
  ],
}

describe('CrewsView SSR', () => {
  for (const locale of ['en', 'id'] as const) {
    it(`shows earnings tab, incomplete warning, and CSV export for managers (${locale})`, () => {
      const html = renderToString(
        <CrewsView
          locale={locale}
          canManageRates
          tab="earnings"
          onTab={() => {}}
          crews={crews}
          workers={workers}
          rates={[]}
          attendance={[]}
          pieceEntries={[]}
          earnings={earnings}
          fromDate="2026-12-01"
          toDate="2026-12-31"
          onFromDate={() => {}}
          onToDate={() => {}}
          error=""
          busy={false}
          onExportCsv={() => {}}
          onAddCrew={() => {}}
          onAddWorker={() => {}}
          onAddRate={() => {}}
          onLogAttendance={() => {}}
          onVoidAttendance={() => {}}
          onLogPieceEntry={() => {}}
          onVoidPieceEntry={() => {}}
          zones={[]}
        />,
      )
      expect(html).not.toMatch(/crews\.(tab|new|code|name|foreman|add|kind|crew|company|payBasis|dailyRate|earnings|export|incomplete)/)
      expect(html).toContain('MISSING_DAILY_RATE')
      expect(html).toContain(locale === 'en' ? 'Export CSV' : 'Ekspor CSV')
      expect(html).toContain('475,000')
    })

    it(`hides pay rates and earnings tab for supervisors (${locale})`, () => {
      const html = renderToString(
        <CrewsView
          locale={locale}
          canManageRates={false}
          tab="roster"
          onTab={() => {}}
          crews={crews}
          workers={workers}
          rates={[]}
          attendance={[]}
          pieceEntries={[]}
          earnings={null}
          fromDate="2026-12-01"
          toDate="2026-12-31"
          onFromDate={() => {}}
          onToDate={() => {}}
          error=""
          busy={false}
          onExportCsv={() => {}}
          onAddCrew={() => {}}
          onAddWorker={() => {}}
          onAddRate={() => {}}
          onLogAttendance={() => {}}
          onVoidAttendance={() => {}}
          onLogPieceEntry={() => {}}
          onVoidPieceEntry={() => {}}
          zones={[]}
        />,
      )
      expect(html).not.toContain('150,000')
      expect(html).not.toContain(locale === 'en' ? 'Earnings' : 'Upah')
      expect(html).not.toContain(locale === 'en' ? 'Edit worker' : 'Ubah pekerja')
      expect(html).toContain(locale === 'en' ? 'Active' : 'Aktif')
    })

    it(`shows worker edit action and active badge for managers (${locale})`, () => {
      const html = renderToString(
        <CrewsView
          locale={locale}
          canManageRates
          tab="roster"
          onTab={() => {}}
          crews={crews}
          workers={[...workers, { ...workers[0], id: 'w2', code: 'W-2', name: 'Andi', active: false }]}
          rates={[]}
          attendance={[]}
          pieceEntries={[]}
          earnings={null}
          fromDate="2026-12-01"
          toDate="2026-12-31"
          onFromDate={() => {}}
          onToDate={() => {}}
          error=""
          busy={false}
          onExportCsv={() => {}}
          onAddCrew={() => {}}
          onAddWorker={() => {}}
          onUpdateWorker={() => {}}
          onAddRate={() => {}}
          onLogAttendance={() => {}}
          onVoidAttendance={() => {}}
          onLogPieceEntry={() => {}}
          onVoidPieceEntry={() => {}}
          zones={[]}
        />,
      )
      expect(html).toContain(locale === 'en' ? 'Edit worker' : 'Ubah pekerja')
      expect(html).toContain(locale === 'en' ? 'Active' : 'Aktif')
      expect(html).toContain(locale === 'en' ? 'Inactive' : 'Nonaktif')
      expect(html).not.toMatch(/crews\.(editWorker|activeStatus|active|inactive)/)
    })
  }
})
