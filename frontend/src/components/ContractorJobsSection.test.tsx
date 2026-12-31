import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { ContractorJob, ContractorJobDetail, CrewWorker } from '../types/api'
import { ContractorJobsView } from './ContractorJobsSection'

const contractor: CrewWorker = {
  id: 'w-2',
  crewId: 'c-1',
  crewCode: 'CRW-1',
  code: 'W-002',
  name: 'Dedi Kurniawan',
  workerKind: 'contractor',
  contractorCompany: 'CV Tani Mandiri',
  userId: null,
  payBasis: 'piece',
  dailyRateIdr: null,
  currency: 'IDR',
  active: true,
}

const openJob: ContractorJob = {
  id: 'j-1',
  jobCode: 'BOR-2026-002',
  contractorWorkerId: 'w-2',
  contractorCode: 'W-002',
  contractorName: 'Dedi Kurniawan',
  contractorCompany: 'CV Tani Mandiri',
  workType: 'dredging',
  title: 'Dredge canal East',
  description: 'Remove silt',
  targetType: 'farm',
  blockId: null,
  zoneId: null,
  waterUnitId: null,
  targetLabel: 'Farm',
  plannedQuantity: 120,
  uomCode: 'm',
  agreedAmountIdr: 3500000,
  currency: 'IDR',
  startDate: '2026-12-01',
  dueDate: '2026-12-15',
  status: 'in_progress',
  workOrderId: null,
  latestProgressPct: 60,
  latestCompletedQuantity: 72,
  progressCount: 1,
  photoCount: 0,
  latestSignOff: null,
  expenseId: null,
  expenseAmountIdr: null,
  expenseReceiptRef: null,
  createdAt: '2026-12-01T00:00:00Z',
}

const signedOffDetail: ContractorJobDetail = {
  job: {
    ...openJob,
    status: 'signed_off',
    latestProgressPct: 100,
  },
  progress: [{
    id: 'p-1',
    jobId: 'j-1',
    progressDate: '2026-12-05',
    progressPct: 100,
    completedQuantity: 120,
    note: 'Done',
    recordedBy: 'u-1',
    createdAt: '2026-12-05T00:00:00Z',
    attachments: [],
  }],
  signOffs: [{
    id: 's-1',
    jobId: 'j-1',
    decision: 'approved',
    note: 'Verified on site',
    noPhotoReason: 'Camera failed',
    photoCount: 0,
    selfSigned: true,
    decidedBy: 'u-1',
    decidedAt: '2026-12-06T00:00:00Z',
  }],
}

const baseProps = {
  farmId: 'f-1',
  today: '2026-12-10',
  contractors: [contractor],
  zones: [],
  blocks: [],
  waterUnits: [],
  statusFilter: '',
  workTypeFilter: '',
  onStatusFilter: () => {},
  onWorkTypeFilter: () => {},
  onSelectJob: () => {},
  onCreateJob: () => {},
  onCancelJob: () => {},
  onLogProgress: () => {},
  onAttachPhoto: () => {},
  onSignOff: () => {},
  onRecordExpense: () => {},
  error: '',
  busy: false,
}

describe('ContractorJobsView SSR', () => {
  for (const locale of ['en', 'id'] as const) {
    it(`renders disclaimer, prompts for no-photo reason, and hides money for supervisor (${locale})`, () => {
      const html = renderToStaticMarkup(
        <ContractorJobsView
          {...baseProps}
          locale={locale}
          canManageMoney={false}
          jobs={[openJob]}
          selectedDetail={{ job: openJob, progress: [], signOffs: [] }}
        />,
      )
      expect(html).not.toContain('crews.jobs.')
      expect(html).not.toContain('3,500,000')
      expect(html).toContain('BOR-2026-002')
      expect(html).toContain(locale === 'en' ? 'Reason for approving without a photo' : 'Alasan menyetujui tanpa foto')
      expect(html).toContain(locale === 'en' ? 'no payments or banking' : 'tanpa pembayaran atau perbankan')
    })

    it(`shows self-signed notice and Record expense action only for managers on signed-off unbooked jobs (${locale})`, () => {
      const mgrHtml = renderToStaticMarkup(
        <ContractorJobsView
          {...baseProps}
          locale={locale}
          canManageMoney
          jobs={[signedOffDetail.job]}
          selectedDetail={signedOffDetail}
        />,
      )
      expect(mgrHtml).toContain(locale === 'en' ? 'same person' : 'orang yang sama')
      expect(mgrHtml).toContain(locale === 'en' ? 'Record expense' : 'Catat pengeluaran')

      const supHtml = renderToStaticMarkup(
        <ContractorJobsView
          {...baseProps}
          locale={locale}
          canManageMoney={false}
          jobs={[signedOffDetail.job]}
          selectedDetail={signedOffDetail}
        />,
      )
      expect(supHtml).not.toContain(locale === 'en' ? 'Record expense' : 'Catat pengeluaran')
    })
  }
})

