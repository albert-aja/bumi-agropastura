/** Alert codes only a person may close, with a reason (the server enforces this). */
export const COMPLIANCE_CODES = ['PHI_CONFLICT_ON_HARVEST', 'RETROACTIVE_PHI_CONFLICT', 'RETROACTIVE_WITHDRAWAL_CONFLICT']

export const needsReason = (code: string, verb: string) => verb === 'resolve' && COMPLIANCE_CODES.includes(code)
