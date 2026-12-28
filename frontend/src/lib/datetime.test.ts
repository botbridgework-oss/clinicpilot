import { describe, expect, it } from 'vitest'

import {
  addDays,
  dayOfMonth,
  formatLongDate,
  formatMonthYear,
  formatTime,
  isIsoDate,
  isoWeekday,
  startOfWeek,
  toTimeInputValue,
  weekDates,
} from '@/lib/datetime'

describe('calendar dates', () => {
  it('adds and subtracts days across month and year ends', () => {
    expect(addDays('2027-03-15', 1)).toBe('2027-03-16')
    expect(addDays('2027-03-31', 1)).toBe('2027-04-01')
    expect(addDays('2027-01-01', -1)).toBe('2026-12-31')
    expect(addDays('2028-02-28', 1)).toBe('2028-02-29')
    expect(addDays('2027-03-15', 7)).toBe('2027-03-22')
  })

  it('numbers weekdays from Monday = 1 to Sunday = 7', () => {
    expect(isoWeekday('2027-03-15')).toBe(1)
    expect(isoWeekday('2027-03-20')).toBe(6)
    expect(isoWeekday('2027-03-21')).toBe(7)
  })

  it('finds the Monday of a week', () => {
    expect(startOfWeek('2027-03-15')).toBe('2027-03-15')
    expect(startOfWeek('2027-03-18')).toBe('2027-03-15')
    expect(startOfWeek('2027-03-21')).toBe('2027-03-15')
    expect(startOfWeek('2027-03-03')).toBe('2027-03-01')
  })

  it('lists the seven days of a week, Monday first', () => {
    expect(weekDates('2027-03-31')).toEqual([
      '2027-03-29',
      '2027-03-30',
      '2027-03-31',
      '2027-04-01',
      '2027-04-02',
      '2027-04-03',
      '2027-04-04',
    ])
  })

  it('recognises ISO dates', () => {
    expect(isIsoDate('2027-03-15')).toBe(true)
    expect(isIsoDate('15-03-2027')).toBe(false)
    expect(isIsoDate('2027-3-5')).toBe(false)
    expect(isIsoDate('')).toBe(false)
    expect(isIsoDate(null)).toBe(false)
  })

  it('formats dates for reading', () => {
    expect(formatLongDate('2027-03-15')).toBe('Monday, 15 March 2027')
    expect(formatMonthYear('2027-03-15')).toBe('March 2027')
    expect(dayOfMonth('2027-03-05')).toBe(5)
  })
})

describe('times', () => {
  it('formats 24-hour times as 12-hour', () => {
    expect(formatTime('09:15:00')).toBe('9:15 AM')
    expect(formatTime('00:00:00')).toBe('12:00 AM')
    expect(formatTime('12:00')).toBe('12:00 PM')
    expect(formatTime('17:45:00')).toBe('5:45 PM')
  })

  it('drops seconds for time inputs', () => {
    expect(toTimeInputValue('09:15:00')).toBe('09:15')
  })
})
