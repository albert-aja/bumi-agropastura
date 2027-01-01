/**
 * Pure RFC 4180 CSV parser, template generator, and row validator for bulk
 * onboarding of blocks and zones (opened/saved from Excel, Sheets, or Calc).
 * Blank numeric cells stay `null` — never coerced to `0`.
 */

export interface OnboardingImportRow {
  rowNumber: number
  kind: 'block' | 'zone'
  code: string
  name: string
  areaM2: number | null
  blockCode: string
  soilCode: string
  errors: string[]
  idempotencyKey: string
}

export interface OnboardingParseResult {
  rows: OnboardingImportRow[]
  validCount: number
  errorCount: number
}

export const ONBOARDING_CSV_TEMPLATE = [
  'kind,code,name,area_m2,block_code,soil_code',
  'block,BLK-N,North Block,5000,,',
  'zone,Z-N1,North Tomato Bed,2500,BLK-N,loam',
  'zone,Z-N2,North Chili Bed,2500,BLK-N,loam',
].join('\n')

/** Parses a single CSV line handling quoted values and escaped double quotes. */
export function splitCsvLine(line: string): string[] {
  const out: string[] = []
  let cur = ''
  let inQuotes = false
  for (let i = 0; i < line.length; i += 1) {
    const ch = line[i]
    if (inQuotes) {
      if (ch === '"') {
        if (line[i + 1] === '"') {
          cur += '"'
          i += 1
        } else {
          inQuotes = false
        }
      } else {
        cur += ch
      }
    } else if (ch === '"') {
      inQuotes = true
    } else if (ch === ',') {
      out.push(cur.trim())
      cur = ''
    } else {
      cur += ch
    }
  }
  out.push(cur.trim())
  return out
}

function deterministicKey(farmId: string, kind: string, code: string): string {
  const raw = `${farmId}:${kind}:${code.toUpperCase()}`
  let h = 2166136261
  for (let i = 0; i < raw.length; i += 1) {
    h ^= raw.charCodeAt(i)
    h = Math.imul(h, 16777619)
  }
  return `import-${kind}-${(h >>> 0).toString(16)}`
}

export function parseOnboardingCsv(
  text: string,
  farmId: string,
  knownSoilCodes: ReadonlySet<string>,
  existingCodes: ReadonlySet<string> = new Set(),
): OnboardingParseResult {
  const lines = text
    .replace(/^\uFEFF/, '')
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter((l) => l.length > 0)

  if (lines.length < 2) {
    return { rows: [], validCount: 0, errorCount: 0 }
  }

  const header = splitCsvLine(lines[0]).map((h) => h.toLowerCase())
  const idx = (name: string) => header.indexOf(name)
  const iKind = idx('kind')
  const iCode = idx('code')
  const iName = idx('name')
  const iArea = idx('area_m2')
  const iBlock = idx('block_code')
  const iSoil = idx('soil_code')

  const seenCodes = new Set<string>()
  const importedBlocks = new Set<string>()
  const rows: OnboardingImportRow[] = []

  for (let r = 1; r < lines.length; r += 1) {
    const cols = splitCsvLine(lines[r])
    const rawKind = (iKind >= 0 ? cols[iKind] : '').toLowerCase()
    const kind: 'block' | 'zone' = rawKind === 'block' ? 'block' : 'zone'
    const code = (iCode >= 0 ? cols[iCode] : '').trim()
    const name = (iName >= 0 ? cols[iName] : '').trim()
    const rawArea = (iArea >= 0 ? cols[iArea] : '').trim()
    const blockCode = (iBlock >= 0 ? cols[iBlock] : '').trim()
    const soilCode = (iSoil >= 0 ? cols[iSoil] : '').trim()
    const errors: string[] = []

    if (rawKind !== 'block' && rawKind !== 'zone') {
      errors.push('invalid_kind')
    }
    if (!code) errors.push('missing_code')
    if (!name) errors.push('missing_name')

    let areaM2: number | null = null
    if (rawArea !== '') {
      const parsed = Number(rawArea)
      if (!Number.isFinite(parsed) || parsed <= 0) {
        errors.push('invalid_area')
      } else {
        areaM2 = parsed
      }
    }

    const codeKey = `${kind}:${code.toUpperCase()}`
    if (code && seenCodes.has(codeKey)) {
      errors.push('duplicate_in_file')
    }
    if (code && existingCodes.has(codeKey)) {
      errors.push('already_exists')
    }
    seenCodes.add(codeKey)

    if (kind === 'block' && code && errors.length === 0) {
      importedBlocks.add(code.toUpperCase())
    }
    if (kind === 'zone') {
      if (!soilCode) {
        errors.push('missing_soil')
      } else if (knownSoilCodes.size > 0 && !knownSoilCodes.has(soilCode.toLowerCase())) {
        errors.push('unknown_soil')
      }
      if (blockCode && !importedBlocks.has(blockCode.toUpperCase()) && !existingCodes.has(`block:${blockCode.toUpperCase()}`)) {
        errors.push('unknown_block')
      }
    }

    rows.push({
      rowNumber: r + 1,
      kind,
      code,
      name,
      areaM2,
      blockCode,
      soilCode,
      errors,
      idempotencyKey: deterministicKey(farmId, kind, code || String(r)),
    })
  }

  const errorCount = rows.filter((r) => r.errors.length > 0).length
  return {
    rows,
    validCount: rows.length - errorCount,
    errorCount,
  }
}
