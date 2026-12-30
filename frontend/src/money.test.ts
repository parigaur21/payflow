import { expect, test } from 'vitest'
import { formatPaise, parseRupees } from './money'

test.each([['250', 25000], ['1,250.5', 125050], ['1.15', 115], ['0.01', 1], ['₹ 99.50', 9950]])('reads %s', (text, paise) => {
  expect(parseRupees(text)).toBe(paise)
})

test.each(['', '0', '-5', '1.234', 'abc', '1e5', '1.'])('refuses "%s"', (text) => {
  expect(parseRupees(text)).toBeNull()
})

test('shows Indian digit groups', () => {
  expect(formatPaise(12345678)).toBe('₹1,23,456.78')
})
