import { describe, expect, it } from 'vitest'

import { formatPhone, isValidIndianMobile, parseIndianMobile, toNationalNumber } from '@/lib/phone'

describe('parseIndianMobile', () => {
  it.each(['9812345678', '+919812345678', '919812345678', '09812345678', '+91 98123 45678', '98123-45678'])(
    'accepts %s',
    (input) => {
      expect(parseIndianMobile(input, false)).toBe('9812345678')
    },
  )

  it.each(['981234567', '98123456789', '5812345678', '1234567890', '+19812345678', '98123abc78', ''])(
    'rejects %s',
    (input) => {
      expect(parseIndianMobile(input, false)).toBeNull()
    },
  )

  it('accepts the 00000 test range only when it is enabled', () => {
    expect(isValidIndianMobile('0000000111', false)).toBe(false)
    expect(isValidIndianMobile('0000000111', true)).toBe(true)
    expect(isValidIndianMobile('+910000000111', true)).toBe(true)
    expect(isValidIndianMobile('0000100111', true)).toBe(false)
  })
})

describe('phone formatting', () => {
  it('groups an E.164 Indian number for reading', () => {
    expect(formatPhone('+919812345678')).toBe('+91 98123 45678')
  })

  it('leaves anything unexpected unchanged', () => {
    expect(formatPhone('12345')).toBe('12345')
  })

  it('strips the country code for the form', () => {
    expect(toNationalNumber('+919812345678')).toBe('9812345678')
  })
})
