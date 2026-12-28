import { COMMON_MEDICINES } from '@/components/prescriptions/commonMedicines'

export const MAX_SUGGESTIONS = 8

/** A name with its lower-case form worked out once, so filtering on each key press stays cheap. */
export interface MedicineOption {
  name: string
  key: string
}

/** The clinic's names (most prescribed first), then common names it does not have yet. */
export function buildMedicineOptions(clinicNames: string[]): MedicineOption[] {
  const seen = new Set<string>()
  const options: MedicineOption[] = []
  for (const name of [...clinicNames, ...COMMON_MEDICINES]) {
    const key = name.toLowerCase()
    if (seen.has(key)) continue
    seen.add(key)
    options.push({ name, key })
  }
  return options
}

/**
 * Names starting with the text, then names with a later word starting with it,
 * then names containing it. Within each group the order of the options is kept.
 */
export function searchMedicines(options: MedicineOption[], text: string): string[] {
  const query = text.trim().toLowerCase()
  if (query === '') return []
  const starts: string[] = []
  const wordStarts: string[] = []
  const contains: string[] = []
  for (const { name, key } of options) {
    const at = key.indexOf(query)
    if (at === 0) {
      starts.push(name)
      if (starts.length === MAX_SUGGESTIONS) break
    } else if (at > 0) {
      if (key.includes(` ${query}`)) wordStarts.push(name)
      // One letter in the middle of a word is noise, not a match.
      else if (query.length > 1) contains.push(name)
    }
  }
  return [...starts, ...wordStarts, ...contains].slice(0, MAX_SUGGESTIONS)
}
