const rupees = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' })

export function formatPaise(paise: number): string {
  return rupees.format(paise / 100)
}

/** Reads "1,250.5" as 125050 paise. Works on text, because 1.15 * 100 is 114.99999999999999. */
export function parseRupees(text: string): number | null {
  const match = /^(\d+)(?:\.(\d{1,2}))?$/.exec(text.replace(/[,\s₹]/g, ''))
  if (!match) return null
  const paise = Number(match[1]) * 100 + Number((match[2] ?? '').padEnd(2, '0'))
  return paise > 0 && Number.isSafeInteger(paise) ? paise : null
}
