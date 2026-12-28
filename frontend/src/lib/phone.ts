/**
 * Indian mobile number rules, mirroring the backend's PhoneNumberPolicy so the
 * form can report a problem before the request is sent. The backend remains
 * the authority.
 */

const REAL_MOBILE = /^[6-9][0-9]{9}$/
const TEST_RANGE = /^00000[0-9]{5}$/

/**
 * Returns the 10-digit national number, or null if the input is not valid.
 *
 * @param allowTestRange accept the unreachable 00000xxxxx range. True only on a
 *   demonstration system, as reported by the server (clinic.demoMode).
 */
export function parseIndianMobile(raw: string, allowTestRange = false): string | null {
  let national = raw.trim().replace(/[\s\-()]/g, '')
  if (national.startsWith('+91')) {
    national = national.slice(3)
  } else if (national.length === 12 && national.startsWith('91')) {
    national = national.slice(2)
  } else if (national.length === 11 && national.startsWith('0')) {
    national = national.slice(1)
  }
  if (REAL_MOBILE.test(national) || (allowTestRange && TEST_RANGE.test(national))) {
    return national
  }
  return null
}

export function isValidIndianMobile(raw: string, allowTestRange = false): boolean {
  return parseIndianMobile(raw, allowTestRange) !== null
}

/** "+919812345678" -> "+91 98123 45678". Anything unexpected is returned unchanged. */
export function formatPhone(e164: string): string {
  const match = /^\+91([0-9]{5})([0-9]{5})$/.exec(e164)
  return match ? `+91 ${match[1]} ${match[2]}` : e164
}

/** "+919812345678" -> "9812345678", for pre-filling the form. */
export function toNationalNumber(e164: string): string {
  return e164.startsWith('+91') ? e164.slice(3) : e164
}
