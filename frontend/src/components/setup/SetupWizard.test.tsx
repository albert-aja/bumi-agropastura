import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { Farm, SetupOptions, SetupProgress, WaterNetwork } from '../../types/api'
import CodeStep from './CodeStep'
import { WizardView } from './SetupWizard'

const farm: Farm = {
  id: 'f1',
  organizationId: 'o1',
  code: 'F-1',
  name: 'Alpha',
  timezone: 'Asia/Jakarta',
  role: 'owner',
  latitude: null,
  longitude: null,
  elevationM: null,
  utmSrid: null,
  provinceCode: null,
}

const options: SetupOptions = { blocks: [], soils: [{ versionId: 's1', code: 'LOAM', name: 'Loam' }], crops: [] }
const network: WaterNetwork = {
  pumps: [], manifolds: [], waterSources: [], nodes: [], edges: [], zoneLinks: [],
}
const progressBase: SetupProgress = {
  location: false,
  blocks: 0,
  zones: 0,
  crops: 0,
  waterLines: 0,
  baseline: false,
  device: false,
  reading: false,
}

describe('SetupWizard SSR', () => {
  for (const locale of ['en', 'id'] as const) {
    it(`without farm shows farm step and disables others (${locale})`, () => {
      const html = renderToString(
        <WizardView
          organizationId="o1"
          farm={null}
          progress={null}
          options={options}
          network={network}
          zones={[]}
          locale={locale}
          onChanged={() => {}}
          onFinish={() => {}}
        />,
      )
      expect(html).not.toContain('wizard.')
      expect(html).toContain('disabled=""')
      expect(html).toContain(locale === 'en' ? 'Save farm' : 'Simpan kebun')
    })

    it(`resumes on zones when blocks exist and zones do not (${locale})`, () => {
      const html = renderToString(
        <WizardView
          organizationId="o1"
          farm={farm}
          progress={{ ...progressBase, blocks: 1, zones: 0 }}
          options={options}
          network={network}
          zones={[]}
          locale={locale}
          onChanged={() => {}}
          onFinish={() => {}}
        />,
      )
      expect(html).not.toContain('wizard.')
      expect(html).toContain(locale === 'en' ? 'Save zone' : 'Simpan zona')
    })

    it(`resumes on crops when blocks were skipped and zones exist (${locale})`, () => {
      const html = renderToString(
        <WizardView
          organizationId="o1"
          farm={farm}
          progress={{ ...progressBase, blocks: 0, zones: 1, crops: 0 }}
          options={options}
          network={network}
          zones={[]}
          locale={locale}
          onChanged={() => {}}
          onFinish={() => {}}
        />,
      )
      expect(html).not.toContain('wizard.')
      expect(html).toContain(locale === 'en' ? 'Save crop' : 'Simpan tanaman')
    })

    it(`renders CodeStep with code, company, and sign-out hint (${locale})`, () => {
      const html = renderToString(<CodeStep locale={locale} onDone={() => {}} onSignOut={() => {}} />)
      expect(html).not.toContain('wizard.')
      expect(html).toContain(locale === 'en' ? 'Setup code' : 'Kode penyiapan')
      expect(html).toContain(locale === 'en' ? 'Company name' : 'Nama perusahaan')
      expect(html).toContain(locale === 'en' ? 'wrong account' : 'akun yang salah')
    })
  }
})
