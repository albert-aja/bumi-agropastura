import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { applyCatalogSelection, applyStockItemSelection, CropTreatmentFormView } from './CropTreatmentForm'
import type { CropProtectionProduct, InvItem, ZoneSummary } from '../types/api'

const noop = () => {}

const ZONE: ZoneSummary = {
  id: 'z-1',
  farmId: 'f-1',
  farmName: 'Farm A',
  code: 'Z1',
  name: 'North Chili Plot',
  areaM2: 1000,
  soilCode: null,
  fieldCapacityMm: null,
  wiltingPointMm: null,
  cropCode: 'CHILI',
  stage: null,
  latestSnapshotId: null,
  latestRunId: null,
  latestSnapshotDate: null,
  latestClosingMm: null,
  latestWaterStatus: null,
  openAlertCount: 0,
  activePhiUntilDate: null,
}

const PRODUCT_PLACEHOLDER: CropProtectionProduct = {
  productId: 'p-1',
  versionId: 'v-1',
  code: 'CP_MANCOZEB',
  name: 'Mancozeb 80 WP',
  activeIngredient: 'Mancozeb',
  category: 'fungicide',
  source: 'global',
  overridesGlobal: false,
  versionNo: 1,
  effectiveFrom: '1970-01-01',
  defaultPhiDays: 14,
  defaultReiHours: 24,
  phiDays: 7,
  reiHours: 24,
  matchedCropOverride: true,
  cropPhiOverrides: { CHILI: 7 },
  isPlaceholder: true,
  notes: 'PLACEHOLDER pending agronomy & label review',
  createdAt: '2026-01-01T00:00:00Z',
}

describe('CropTreatmentForm', () => {
  it('prefills productName, phiDays, and reiHours from catalog selection', () => {
    const prefill = applyCatalogSelection(PRODUCT_PLACEHOLDER, '')
    expect(prefill).toEqual({
      productVersionId: 'v-1',
      productName: 'Mancozeb 80 WP',
      phiDays: '7',
      reiHours: '24',
    })
  })

  it('preserves null reiHours as blank string and resets custom product without coercing phiDays to 0', () => {
    const noRei = applyCatalogSelection({ ...PRODUCT_PLACEHOLDER, reiHours: null }, '')
    expect(noRei.reiHours).toBe('')

    const custom = applyCatalogSelection(null, 'Custom Spray')
    expect(custom).toEqual({
      productVersionId: '',
      productName: 'Custom Spray',
      phiDays: '',
      reiHours: '',
    })
  })

  it('renders placeholder warning when selected catalog product isPlaceholder is true and hides it for custom', () => {
    const withNotice = renderToString(
      <CropTreatmentFormView
        locale="en"
        zones={[ZONE]}
        zoneId="z-1"
        search=""
        catalog={[PRODUCT_PLACEHOLDER]}
        catalogErr=""
        selectedVersionId="v-1"
        selectedProduct={PRODUCT_PLACEHOLDER}
        productName="Mancozeb 80 WP"
        appliedAt="2026-06-01T08:00"
        phiDays="7"
        reiHours="24"
        notes=""
        busy={false}
        err=""
        done={false}
        canSubmit={true}
        onZoneChange={noop}
        onSearchChange={noop}
        onProductSelect={noop}
        onProductNameChange={noop}
        onAppliedAtChange={noop}
        onPhiDaysChange={noop}
        onReiHoursChange={noop}
        onNotesChange={noop}
        onSubmit={noop}
      />,
    )
    expect(withNotice).toContain('Placeholder waiting days — verify against the physical product label.')
    expect(withNotice).toContain('Crop-specific override')

    const customView = renderToString(
      <CropTreatmentFormView
        locale="en"
        zones={[ZONE]}
        zoneId="z-1"
        search=""
        catalog={[PRODUCT_PLACEHOLDER]}
        catalogErr=""
        selectedVersionId=""
        selectedProduct={null}
        productName="Custom Spray"
        appliedAt=""
        phiDays=""
        reiHours=""
        notes=""
        busy={false}
        err=""
        done={false}
        canSubmit={false}
        onZoneChange={noop}
        onSearchChange={noop}
        onProductSelect={noop}
        onProductNameChange={noop}
        onAppliedAtChange={noop}
        onPhiDaysChange={noop}
        onReiHoursChange={noop}
        onNotesChange={noop}
        onSubmit={noop}
      />,
    )
    expect(customView).not.toContain('Placeholder waiting days')
    expect(customView).toContain('Custom / not in catalog')
  })

  it('prefills treatment fields from linked spray stock item and clears on unlink', () => {
    const sprayItem: InvItem = {
      id: 'item-1',
      code: 'SPR-01',
      name: 'Mancozeb Tank',
      category: 'crop_protection',
      uomCode: 'L',
      reorderThreshold: null,
      cropProtectionProductId: 'p-1',
      cropProtectionProductCode: 'CP_MANCOZEB',
      cropProtectionProductName: 'Mancozeb 80 WP',
      cropProtectionActiveIngredient: 'Mancozeb',
      cropProtectionVersionId: 'v-1',
      defaultPhiDays: 14,
      defaultReiHours: 24,
    }
    expect(applyStockItemSelection(sprayItem, '')).toEqual({
      inventoryItemId: 'item-1',
      productVersionId: 'v-1',
      productName: 'Mancozeb 80 WP',
      phiDays: '14',
      reiHours: '24',
      uomCode: 'L',
    })
    expect(applyStockItemSelection(null, 'Manual')).toEqual({
      inventoryItemId: '',
      productVersionId: '',
      productName: 'Manual',
      phiDays: '',
      reiHours: '',
      uomCode: '',
    })
  })

  it('warns about a critical stage without blocking the save', () => {
    const html = renderToString(
      <CropTreatmentFormView
        locale="en"
        zones={[ZONE]}
        zoneId="z-1"
        search=""
        catalog={[]}
        catalogErr=""
        selectedVersionId=""
        selectedProduct={null}
        stageCues={[{
          id: 'c-1',
          code: 'CRITICAL_STAGE',
          subjectType: 'zone',
          subjectId: 'z-1',
          subjectLabel: 'North Chili Plot',
          showFrom: '2026-01-01T00:00:00Z',
          showUntil: '2100-01-01T00:00:00Z',
          params: { cropName: 'Corn', kind: 'silking', expectedOn: null },
          placeholder: true,
        }]}
        productName="Custom Spray"
        appliedAt="2026-06-01T08:00"
        phiDays="7"
        reiHours=""
        notes=""
        busy={false}
        err=""
        done={false}
        canSubmit={true}
        onZoneChange={noop}
        onSearchChange={noop}
        onProductSelect={noop}
        onProductNameChange={noop}
        onAppliedAtChange={noop}
        onPhiDaysChange={noop}
        onReiHoursChange={noop}
        onNotesChange={noop}
        onSubmit={noop}
      />,
    )
    expect(html).toContain('Corn is silking. Check with your supervisor before spraying.')
    expect(html).not.toContain('disabled=""')
  })
})
