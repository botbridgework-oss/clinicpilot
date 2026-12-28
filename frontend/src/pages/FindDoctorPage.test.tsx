import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, it, vi } from 'vitest'

import { FindDoctorPage } from '@/pages/FindDoctorPage'
import { findDoctors, type ListedDoctor } from '@/services/onlineBooking'
import { renderPage } from '@/test/render'

vi.mock('@/services/onlineBooking', async (original) => ({
  ...(await original<typeof import('@/services/onlineBooking')>()),
  findDoctors: vi.fn(),
}))

const DOCTOR: ListedDoctor = {
  id: 'd1', fullName: 'Dr Synthetic Alpha', qualification: 'MBBS', speciality: 'Dental', clinicName: 'Synthetic Clinic A',
  address: '1 Test Road', city: 'Pune', state: 'Maharashtra', slug: 'synthetic-alpha',
}

beforeEach(() => vi.clearAllMocks())

it('finds a doctor and leads to that doctor’s booking page', async () => {
  const user = userEvent.setup()
  vi.mocked(findDoctors).mockImplementation(async (text) => (text === 'nobody' ? [] : [DOCTOR]))
  renderPage(<FindDoctorPage />)

  expect(await screen.findByRole('link', { name: 'Book with Dr Synthetic Alpha' })).toHaveAttribute(
    'href',
    '/dr/synthetic-alpha',
  )
  await user.type(screen.getByRole('searchbox', { name: 'Search doctors' }), 'nobody')
  expect(await screen.findByText('No doctor matches that')).toBeInTheDocument()
})

it('lists one speciality when it is clicked, and everyone when it is clicked again', async () => {
  const user = userEvent.setup()
  vi.mocked(findDoctors).mockImplementation(async (_, speciality) => (speciality === 'dermatologist' ? [] : [DOCTOR]))
  renderPage(<FindDoctorPage />)

  await user.click(screen.getByRole('button', { name: 'Dentist' }))
  await waitFor(() => expect(vi.mocked(findDoctors).mock.lastCall?.slice(0, 2)).toEqual(['', 'dentist']))
  expect(await screen.findByRole('heading', { name: 'Dentist (1)' })).toBeInTheDocument()
  expect(screen.getByTestId('location')).toHaveTextContent('?speciality=dentist')

  await user.click(screen.getByRole('button', { name: 'Dermatologist' }))
  expect(await screen.findByText('No Dermatologist is listed yet')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Dermatologist' }))
  expect(await screen.findByRole('heading', { name: 'All doctors (1)' })).toBeInTheDocument()
})

it('says so when no clinic is listed', async () => {
  vi.mocked(findDoctors).mockResolvedValue([])
  renderPage(<FindDoctorPage />)
  expect(await screen.findByText('No clinics are listed yet')).toBeInTheDocument()
})
