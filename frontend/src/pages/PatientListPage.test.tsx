import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { PatientListPage } from '@/pages/PatientListPage'
import { ApiError } from '@/services/http'
import { listPatients } from '@/services/patients'
import { makePage, makePatient } from '@/test/fixtures'
import { renderPage } from '@/test/render'

// The QR waiting list has its own tests (SelfRegistration.test.tsx); here it is left out.
vi.mock('@/components/patients/PendingRegistrations', () => ({ PendingRegistrations: () => null }))

vi.mock('@/services/patients', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/patients')>()),
  listPatients: vi.fn(),
}))

const listPatientsMock = vi.mocked(listPatients)

const asha = makePatient()
const ravi = makePatient({
  id: 'a0000000-0002-4000-8000-000000000002',
  patientCode: 'P-000002',
  fullName: 'Ravi Synthetic',
  phone: '+910000000112',
  gender: 'MALE',
  ageYears: 52,
  dobEstimated: true,
})

function renderList(route = '/patients') {
  return renderPage(<PatientListPage />, { route, path: '/patients' })
}

beforeEach(() => {
  listPatientsMock.mockReset()
  window.scrollTo = vi.fn()
})

describe('PatientListPage', () => {
  it('shows a loading state, then the patients', async () => {
    let resolve: (page: ReturnType<typeof makePage>) => void = () => {}
    listPatientsMock.mockReturnValue(new Promise((done) => (resolve = done)))

    renderList()

    expect(screen.getByRole('status', { name: 'Loading patients' })).toBeInTheDocument()

    resolve(makePage([asha, ravi]))

    const table = await screen.findByRole('table')
    expect(screen.queryByRole('status', { name: 'Loading patients' })).not.toBeInTheDocument()
    expect(within(table).getByRole('link', { name: 'Asha Synthetic' })).toHaveAttribute(
      'href',
      `/patients/${asha.id}`,
    )
    expect(within(table).getByText('P-000002')).toBeInTheDocument()
    expect(within(table).getByText('+91 00000 00112')).toBeInTheDocument()
    expect(within(table).getByText('~52 yrs · Male')).toBeInTheDocument()
    expect(screen.getByText('2 registered')).toBeInTheDocument()
  })

  it('asks for the first page with no search by default', async () => {
    listPatientsMock.mockResolvedValue(makePage([asha]))

    renderList()

    await screen.findByRole('table')
    expect(listPatientsMock).toHaveBeenCalledWith({ query: '', page: 0, size: 20 }, expect.anything())
  })

  it('shows an empty state with a way to register when the clinic has no patients', async () => {
    listPatientsMock.mockResolvedValue(makePage([]))

    renderList()

    expect(await screen.findByRole('heading', { name: 'No patients yet' })).toBeInTheDocument()
    expect(screen.getAllByRole('link', { name: 'Register patient' })[0]).toHaveAttribute('href', '/patients/new')
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  })

  it('shows an error state and loads again on retry', async () => {
    listPatientsMock.mockRejectedValueOnce(new ApiError(0, 'Cannot reach the server. Check your connection and try again.'))
    listPatientsMock.mockResolvedValueOnce(makePage([asha]))
    const user = userEvent.setup()

    renderList()

    const alert = await screen.findByRole('alert')
    expect(within(alert).getByText('Patients could not be loaded')).toBeInTheDocument()
    expect(within(alert).getByText(/Cannot reach the server/)).toBeInTheDocument()

    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('table')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('searches after typing pauses and puts the search in the URL', async () => {
    listPatientsMock.mockImplementation(async ({ query }) =>
      query === 'ravi' ? makePage([ravi]) : makePage([asha, ravi]),
    )
    const user = userEvent.setup()

    renderList()
    await screen.findByRole('link', { name: 'Asha Synthetic' })

    await user.type(screen.getByRole('searchbox', { name: 'Search patients' }), 'ravi')

    await waitFor(() =>
      expect(listPatientsMock).toHaveBeenCalledWith({ query: 'ravi', page: 0, size: 20 }, expect.anything()),
    )
    await waitFor(() => expect(screen.queryByRole('link', { name: 'Asha Synthetic' })).not.toBeInTheDocument())
    expect(screen.getByRole('link', { name: 'Ravi Synthetic' })).toBeInTheDocument()
    expect(screen.getByTestId('location')).toHaveTextContent('/patients?q=ravi')
    expect(screen.getByText('1 found')).toBeInTheDocument()
    // One request per pause in typing, not one per keystroke.
    expect(listPatientsMock.mock.calls.some(([params]) => params.query === 'ra')).toBe(false)
  })

  it('shows a no-results state that can go back to all patients', async () => {
    listPatientsMock.mockImplementation(async ({ query }) => (query ? makePage([]) : makePage([asha])))
    const user = userEvent.setup()

    renderList('/patients?q=nobody')

    expect(await screen.findByRole('heading', { name: 'No patients match your search' })).toBeInTheDocument()
    expect(screen.getByRole('searchbox', { name: 'Search patients' })).toHaveValue('nobody')

    await user.click(screen.getByRole('button', { name: 'Show all patients' }))

    expect(await screen.findByRole('link', { name: 'Asha Synthetic' })).toBeInTheDocument()
    expect(screen.getByRole('searchbox', { name: 'Search patients' })).toHaveValue('')
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/patients$/)
  })

  it('pages through results', async () => {
    listPatientsMock.mockImplementation(async ({ page }) =>
      page === 0
        ? makePage([asha], { page: 0, totalItems: 21, totalPages: 2 })
        : makePage([ravi], { page: 1, totalItems: 21, totalPages: 2 }),
    )
    const user = userEvent.setup()

    renderList()

    await screen.findByRole('link', { name: 'Asha Synthetic' })
    const pagination = screen.getByRole('navigation', { name: 'Pagination' })
    expect(pagination).toHaveTextContent('Showing 1–20 of 21 patients')
    expect(within(pagination).getByRole('button', { name: 'Previous' })).toBeDisabled()

    await user.click(within(pagination).getByRole('button', { name: 'Next' }))

    expect(await screen.findByRole('link', { name: 'Ravi Synthetic' })).toBeInTheDocument()
    expect(listPatientsMock).toHaveBeenLastCalledWith({ query: '', page: 1, size: 20 }, expect.anything())
    expect(screen.getByTestId('location')).toHaveTextContent('/patients?page=2')
    await waitFor(() =>
      expect(screen.getByRole('navigation', { name: 'Pagination' })).toHaveTextContent(
        'Showing 21–21 of 21 patients',
      ),
    )
    expect(
      within(screen.getByRole('navigation', { name: 'Pagination' })).getByRole('button', { name: 'Next' }),
    ).toBeDisabled()
  })

  it('opens the page named in the URL', async () => {
    listPatientsMock.mockResolvedValue(makePage([ravi], { page: 2, totalItems: 41, totalPages: 3 }))

    renderList('/patients?q=syn&page=3')

    await screen.findByRole('link', { name: 'Ravi Synthetic' })
    expect(listPatientsMock).toHaveBeenCalledWith({ query: 'syn', page: 2, size: 20 }, expect.anything())
  })
})
