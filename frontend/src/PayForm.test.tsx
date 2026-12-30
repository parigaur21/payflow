import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { PayForm } from './PayForm'

const fetchMock = vi.fn()
const keys = () => fetchMock.mock.calls.map(([, options]) => options.headers['Idempotency-Key'])
const ok = () => Promise.resolve(new Response('{}', { status: 201 }))

beforeEach(() => { fetchMock.mockReset(); vi.stubGlobal('fetch', fetchMock) })
afterEach(cleanup)

async function fillAndSend(amount: string) {
  const user = userEvent.setup()
  await user.type(screen.getByLabelText("Receiver's email"), 'ravi@example.com')
  await user.type(screen.getByLabelText('Amount in rupees'), amount)
  await user.click(screen.getByRole('button', { name: 'Send' }))
  return user
}

test('pressing Send again after a lost reply reuses the key', async () => {
  fetchMock.mockRejectedValueOnce(new TypeError('network')).mockImplementation(ok)
  const onPaid = vi.fn()
  render(<PayForm kind="send" onPaid={onPaid} />)
  const user = await fillAndSend('50')
  await screen.findByRole('alert')
  await user.click(screen.getByRole('button', { name: 'Send' }))
  await vi.waitFor(() => expect(onPaid).toHaveBeenCalledOnce())
  expect(keys()).toHaveLength(2)
  expect(keys()[0]).toBe(keys()[1])
})

test('a new payment gets a new key, even with the same details', async () => {
  fetchMock.mockImplementation(ok)
  const onPaid = vi.fn()
  render(<PayForm kind="send" onPaid={onPaid} />)
  await fillAndSend('50')
  await vi.waitFor(() => expect(onPaid).toHaveBeenCalledTimes(1))
  await screen.findByRole('button', { name: 'Send' })
  expect(screen.getByLabelText<HTMLInputElement>('Amount in rupees').value).toBe('')
  await fillAndSend('50')
  await vi.waitFor(() => expect(onPaid).toHaveBeenCalledTimes(2))
  expect(keys()[0]).not.toBe(keys()[1])
})

test('a bad amount is explained and nothing is sent', async () => {
  render(<PayForm kind="send" onPaid={() => {}} />)
  await fillAndSend('1.234')
  expect(screen.getByText(/Enter an amount/)).toBeTruthy()
  expect(fetchMock).not.toHaveBeenCalled()
})
