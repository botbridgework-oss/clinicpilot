import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent, { type UserEvent } from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { App } from '@/App'
import { AuthProvider } from '@/hooks/useAuth'
import { initials, navigationFor, roleLabel } from '@/lib/navigation'
import { COLLEAGUE, createFakeApi, FAKE_PASSWORD, OWNER, RECEPTIONIST } from '@/test/fakeApi'

/**
 * The whole application, driven through its real screens: routing, sign-in,
 * role menus, and every module talking to the API over fetch. Only the
 * server is replaced, by the in-memory stand-in in src/test/fakeApi.ts.
 * Nothing in src/services is mocked.
 */

function Where() {
  const location = useLocation()
  return <div data-testid="location">{location.pathname + location.search}</div>
}

let api: ReturnType<typeof createFakeApi>

function renderApp(route = '/', options: { demoMode?: boolean } = {}) {
  api = createFakeApi(options)
  vi.stubGlobal('fetch', api.fetch)
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[route]}>
        <AuthProvider>
          <App />
        </AuthProvider>
        <Where />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

const here = () => screen.getByTestId('location').textContent

async function signIn(user: UserEvent, phone: string, password = FAKE_PASSWORD) {
  await user.type(await screen.findByLabelText('Mobile number'), phone)
  await user.type(screen.getByLabelText('Password'), password)
  await user.click(screen.getByRole('button', { name: 'Sign in' }))
}

/** The sidebar menu. (Styles do not apply in tests, so the sidebar is always in the document.) */
function menu() {
  return within(screen.getAllByRole('navigation', { name: 'Main' })[0])
}

async function signOut(user: UserEvent) {
  await user.click(screen.getByRole('button', { name: /^Account: / }))
  await user.click(screen.getByRole('button', { name: 'Sign out' }))
  await screen.findByRole('button', { name: 'Sign in' })
}

beforeEach(() => {
  window.scrollTo = vi.fn()
  URL.createObjectURL = vi.fn(() => 'blob:synthetic-pdf')
  URL.revokeObjectURL = vi.fn()
})

describe('sign-in and routing', () => {
  it('sends a signed-out visitor to sign in, then on to the page they asked for', async () => {
    const user = userEvent.setup()
    renderApp('/reports?from=2027-03-01&to=2027-03-15')

    expect(await screen.findByRole('button', { name: 'Sign in' })).toBeInTheDocument()
    expect(here()).toBe('/login')

    await signIn(user, OWNER.phone)

    expect(await screen.findByRole('heading', { level: 1, name: 'Reports' })).toBeInTheDocument()
    expect(here()).toBe('/reports?from=2027-03-01&to=2027-03-15')
  })

  it('refuses a wrong password and stays on the sign-in page', async () => {
    const user = userEvent.setup()
    renderApp()

    await signIn(user, OWNER.phone, 'wrong-password')

    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid mobile number or password')
    expect(here()).toBe('/login')
    expect(screen.queryByRole('navigation', { name: 'Main' })).not.toBeInTheDocument()
  })

  it('lands on the dashboard, and sends unknown addresses there too', async () => {
    const user = userEvent.setup()
    renderApp('/no/such/page')

    await signIn(user, RECEPTIONIST.phone)

    expect(await screen.findByRole('heading', { level: 1, name: `Welcome, ${RECEPTIONIST.name}` })).toBeInTheDocument()
    expect(here()).toBe('/')
  })

  it('signing out returns to the sign-in page and protects every page again', async () => {
    const user = userEvent.setup()
    renderApp('/patients')
    await signIn(user, RECEPTIONIST.phone)
    await screen.findByRole('heading', { level: 1, name: 'Patients' })

    await signOut(user)

    expect(here()).toBe('/login')
    expect(screen.queryByRole('heading', { level: 1, name: 'Patients' })).not.toBeInTheDocument()
  })
})

describe('navigation', () => {
  it('reaches every page from the sidebar and highlights the current one', async () => {
    const user = userEvent.setup()
    renderApp()
    await signIn(user, OWNER.phone)
    await screen.findByRole('heading', { level: 1, name: `Welcome, ${OWNER.name}` })

    const pages: [string, string, string][] = [
      ['Queue', "Today's queue", '/queue'],
      ['Appointments', 'Appointments', '/appointments'],
      ['Patients', 'Patients', '/patients'],
      ['Messages', 'Messages', '/messages'],
      ['Reports', 'Reports', '/reports'],
      ['Clinic profile', 'Clinic profile', '/settings/clinic'],
      ['Working hours', 'Working hours', '/settings/hours'],
      ['Dashboard', `Welcome, ${OWNER.name}`, '/'],
    ]
    for (const [link, heading, path] of pages) {
      await user.click(menu().getByRole('link', { name: link }))
      expect(await screen.findByRole('heading', { level: 1, name: heading })).toBeInTheDocument()
      expect(here()).toBe(path)
      expect(menu().getByRole('link', { name: link })).toHaveAttribute('aria-current', 'page')
      // Exactly one menu entry is current.
      expect(menu().getAllByRole('link').filter((item) => item.getAttribute('aria-current') === 'page')).toHaveLength(1)
    }
  })

  it('shows the clinic name as the brand, and the user and role in the account menu', async () => {
    const user = userEvent.setup()
    renderApp()
    await signIn(user, OWNER.phone)

    // The brand at the top of the sidebar is the clinic's own name, and links home.
    expect(await screen.findByRole('link', { name: /Synthetic Clinic A/ })).toHaveAttribute('href', '/')

    await user.click(screen.getByRole('button', { name: `Account: ${OWNER.name}` }))
    const account = screen.getByRole('region', { name: 'Account' })
    expect(account).toHaveTextContent(OWNER.name)
    expect(account).toHaveTextContent('Doctor · Clinic owner')
    expect(account).toHaveTextContent('Synthetic Clinic A')

    await user.keyboard('{Escape}')
    expect(screen.queryByRole('region', { name: 'Account' })).not.toBeInTheDocument()
  })

  it('opens the menu as a drawer on small screens and closes it after navigating', async () => {
    const user = userEvent.setup()
    renderApp()
    await signIn(user, RECEPTIONIST.phone)
    await screen.findByRole('heading', { level: 1, name: `Welcome, ${RECEPTIONIST.name}` })
    expect(screen.queryByRole('dialog', { name: 'Menu' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Open menu' }))
    const drawer = screen.getByRole('dialog', { name: 'Menu' })
    await user.click(within(drawer).getByRole('link', { name: 'Patients' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Patients' })).toBeInTheDocument()
    expect(screen.queryByRole('dialog', { name: 'Menu' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Open menu' }))
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog', { name: 'Menu' })).not.toBeInTheDocument()
  })

  it('shows the demo banner only when the server says it is a demo system', async () => {
    const user = userEvent.setup()
    const { unmount } = renderApp()
    await signIn(user, OWNER.phone)
    await screen.findByRole('heading', { level: 1, name: `Welcome, ${OWNER.name}` })
    expect(screen.queryByText(/^Demo mode: this clinic's data is synthetic/)).not.toBeInTheDocument()
    unmount()
    window.sessionStorage.clear()

    renderApp('/', { demoMode: true })
    await signIn(user, OWNER.phone)

    expect(await screen.findByText(/^Demo mode: this clinic's data is synthetic/)).toBeInTheDocument()
  })
})

describe('role-based menus', () => {
  it('gives a receptionist the day-to-day pages and no settings', async () => {
    const user = userEvent.setup()
    renderApp()
    await signIn(user, RECEPTIONIST.phone)
    await screen.findByRole('heading', { level: 1, name: `Welcome, ${RECEPTIONIST.name}` })

    expect(menu().getAllByRole('link').map((link) => link.textContent)).toEqual([
      'Dashboard', 'Queue', 'Appointments', 'Patients', 'Patient Recall', 'Messages', 'Reports',
    ])
    expect(menu().queryByText('Settings')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: `Account: ${RECEPTIONIST.name}` }))
    const account = screen.getByRole('region', { name: 'Account' })
    expect(account).toHaveTextContent('Receptionist')
    expect(within(account).queryByRole('link', { name: 'Clinic profile' })).not.toBeInTheDocument()
  })

  it('takes a receptionist who types a settings address back to the dashboard', async () => {
    const user = userEvent.setup()
    renderApp('/settings/clinic')
    await signIn(user, RECEPTIONIST.phone)

    expect(await screen.findByRole('heading', { level: 1, name: `Welcome, ${RECEPTIONIST.name}` })).toBeInTheDocument()
    expect(here()).toBe('/')
    expect(api.calls).not.toContain('PUT /api/v1/clinic')
  })

  it('gives a doctor the settings group as well', async () => {
    const user = userEvent.setup()
    renderApp()
    await signIn(user, COLLEAGUE.phone)
    await screen.findByRole('heading', { level: 1, name: `Welcome, ${COLLEAGUE.name}` })

    expect(menu().getAllByRole('link').map((link) => link.textContent)).toEqual([
      'Dashboard', 'Queue', 'Appointments', 'Patients', 'Patient Recall', 'Messages', 'Reports',
      'Clinic profile', 'Working hours',
    ])
    expect(menu().getByText('Settings')).toBeInTheDocument()
  })

  it('lets a non-owner doctor read the clinic profile but edit only their own credentials', async () => {
    const user = userEvent.setup()
    renderApp('/settings/clinic')
    await signIn(user, COLLEAGUE.phone)

    expect(await screen.findByText('View only')).toBeInTheDocument()
    expect(await screen.findByLabelText(/^Clinic name/)).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Save clinic profile' })).not.toBeInTheDocument()

    const own = within(await screen.findByRole('form', { name: COLLEAGUE.name }))
    const others = within(screen.getByRole('form', { name: OWNER.name }))
    expect(others.getByLabelText('Registration number')).toBeDisabled()
    expect(others.queryByRole('button', { name: 'Save credentials' })).not.toBeInTheDocument()

    await user.type(own.getByLabelText('Registration number'), 'SYN-MH-0002')
    await user.click(own.getByRole('button', { name: 'Save credentials' }))

    expect(await own.findByText('Saved')).toBeInTheDocument()
    expect(api.calls).toContain('PUT /api/v1/doctors/doctor-2/credentials')
  })

  it('shows revenue to the owner and hides it from the front desk', async () => {
    const user = userEvent.setup()
    renderApp('/reports')
    await signIn(user, RECEPTIONIST.phone)

    expect(await screen.findByText('Revenue is shown to the clinic owner only')).toBeInTheDocument()
    expect(screen.queryByText('Total billed')).not.toBeInTheDocument()

    await signOut(user)
    await signIn(user, OWNER.phone)
    await screen.findByRole('heading', { level: 1, name: `Welcome, ${OWNER.name}` })
    await user.click(menu().getByRole('link', { name: 'Reports' }))

    expect(await screen.findByText('Total billed')).toBeInTheDocument()
  })

  it('defines the menus as data', () => {
    const labels = (role: 'DOCTOR' | 'RECEPTIONIST') =>
      navigationFor({ role }).flatMap((group) => group.items.map((item) => item.label))

    expect(labels('RECEPTIONIST')).toEqual(['Dashboard', 'Queue', 'Appointments', 'Patients', 'Patient Recall', 'Messages', 'Reports'])
    expect(labels('DOCTOR')).toEqual([...labels('RECEPTIONIST'), 'Clinic profile', 'Working hours'])
    expect(navigationFor({ role: 'DOCTOR', owner: true }).at(-1)?.items.map((item) => item.label)).toEqual([
      'Clinic profile',
      'Working hours',
      'Staff',
    ])
    expect(roleLabel({ role: 'DOCTOR', owner: true })).toBe('Doctor · Clinic owner')
    expect(roleLabel({ role: 'DOCTOR', owner: false })).toBe('Doctor')
    expect(initials('Dr. Anita Deshmukh')).toBe('AD')
    expect(initials('Meera')).toBe('M')
  })
})

describe('a clinic day, end to end', () => {
  it('goes from registration to booking, queue, prescription, billing and the report', async () => {
    const user = userEvent.setup()
    renderApp()

    // -- The front desk registers a patient ------------------------------------
    await signIn(user, RECEPTIONIST.phone)
    await screen.findByRole('heading', { level: 1, name: `Welcome, ${RECEPTIONIST.name}` })
    expect(await screen.findByRole('heading', { name: 'No appointments today' })).toBeInTheDocument()

    await user.click(menu().getByRole('link', { name: 'Patients' }))
    expect(await screen.findByRole('heading', { name: 'No patients yet' })).toBeInTheDocument()
    await user.click(screen.getAllByRole('link', { name: 'Register patient' })[0])
    await user.type(await screen.findByLabelText(/Full name/), 'Asha Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '9812345678')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'FEMALE')
    await user.type(screen.getByLabelText(/Age in years/), '36')
    await user.click(screen.getByRole('button', { name: 'Register patient' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Asha Synthetic' })).toBeInTheDocument()
    expect(screen.getByText('P-000001')).toBeInTheDocument()
    expect(await screen.findByText('No prescriptions yet.')).toBeInTheDocument()

    // -- ... and books a time with the doctor, from the patient's page ----------
    await user.click(screen.getByRole('link', { name: 'Book appointment' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Book appointment' })).toBeInTheDocument()
    expect(await screen.findByText('Asha Synthetic')).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('Doctor'), 'doctor-1')
    await user.click(await screen.findByRole('button', { name: '9:15 AM' }))
    await user.type(screen.getByLabelText(/Reason for visit/), 'Synthetic reason')
    await user.click(screen.getByRole('button', { name: 'Book appointment' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Appointments' })).toBeInTheDocument()
    const bookedRow = (await screen.findByRole('link', { name: 'Asha Synthetic' })).closest('li') as HTMLElement
    expect(bookedRow).toHaveTextContent('Booked')
    expect(bookedRow).toHaveTextContent('9:15 AM')

    // -- The patient arrives: check-in gives a token ---------------------------
    await user.click(menu().getByRole('link', { name: 'Queue' }))
    await user.click(await screen.findByRole('button', { name: 'Check in: Asha Synthetic' }))
    expect(await within(screen.getByRole('region', { name: 'Waiting' })).findByLabelText('Token 1')).toBeInTheDocument()

    // The front desk cannot write a prescription.
    await user.click(screen.getByRole('link', { name: 'Prescription: Asha Synthetic' }))
    expect(await screen.findByText('Only a doctor can write a prescription.')).toBeInTheDocument()

    // Patient search works from any page.
    await user.type(screen.getByRole('combobox', { name: 'Search patients' }), 'ash')
    await user.click(await screen.findByRole('option', { name: /Asha Synthetic/ }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Asha Synthetic' })).toBeInTheDocument()

    await signOut(user)

    // -- The doctor signs in on the same computer. They start at the dashboard,
    //    not on the patient page the receptionist had open.
    await signIn(user, OWNER.phone)
    await waitFor(() => expect(here()).toBe('/'))
    await screen.findByRole('heading', { level: 1, name: `Welcome, ${OWNER.name}` })
    const queuePanel = await screen.findByRole('region', { name: 'In the queue' })
    expect(await within(queuePanel).findByText('Token 1')).toBeInTheDocument()
    expect(within(queuePanel).getByRole('link', { name: 'Asha Synthetic' })).toBeInTheDocument()

    const bell = await screen.findByRole('button', { name: 'Notifications, 1 needing attention' })
    await user.click(bell)
    const notices = screen.getByRole('region', { name: 'Notifications' })
    expect(notices).toHaveTextContent('1 patient is waiting')
    await user.click(within(notices).getByRole('link', { name: /1 patient is waiting/ }))
    expect(await screen.findByRole('heading', { level: 1, name: "Today's queue" })).toBeInTheDocument()

    // -- Consultation and prescription -----------------------------------------
    await user.click(await screen.findByRole('button', { name: 'Start consultation: Asha Synthetic' }))
    expect(await within(screen.getByRole('region', { name: 'In consultation' })).findByText('Asha Synthetic')).toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: 'Prescription: Asha Synthetic' }))
    await user.click(await screen.findByRole('button', { name: 'Start prescription' }))
    await user.type(await screen.findByLabelText(/^Diagnosis/), 'Synthetic diagnosis')
    const firstMedicine = within(screen.getByRole('group', { name: 'Medicine 1' }))
    await user.type(firstMedicine.getByLabelText('Medicine'), 'Synthetic Medicine 1')
    await user.type(firstMedicine.getByLabelText('Dosage'), '500 mg')
    await user.type(firstMedicine.getByLabelText('Frequency'), '1-0-1')
    await user.type(firstMedicine.getByLabelText('Duration'), '5 days')
    await user.click(screen.getByRole('button', { name: 'Sign prescription' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Sign prescription' }))

    expect(await screen.findByText(/^Signed electronically by Dr\. Test Alpha on /)).toBeInTheDocument()
    expect(within(screen.getByRole('table')).getByText('Synthetic Medicine 1')).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: /Diagnosis/ })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'View and print PDF' }))
    expect(await screen.findByTitle('Prescription PDF')).toHaveAttribute('src', 'blob:synthetic-pdf')
    await user.click(screen.getByRole('button', { name: 'Close prescription' }))

    // -- Billing. Signing the prescription already completed the visit. --------
    await user.click(menu().getByRole('link', { name: 'Queue' }))
    expect(await within(await screen.findByRole('region', { name: 'Finished' })).findByText('Asha Synthetic')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Complete: Asha Synthetic' })).not.toBeInTheDocument()
    await user.click(await screen.findByRole('button', { name: 'Billing: Asha Synthetic' }))
    const billing = within(screen.getByRole('dialog', { name: 'Billing' }))
    await user.type(await billing.findByLabelText('Bill amount (₹)'), '600')
    await user.click(billing.getByRole('button', { name: 'Save bill' }))
    const received = await billing.findByLabelText('Amount received (₹)')
    await user.clear(received)
    await user.type(received, '400')
    await user.selectOptions(billing.getByLabelText('Paid by'), 'UPI')
    await user.click(billing.getByRole('button', { name: 'Record payment' }))
    await waitFor(() => expect(api.state.payments).toHaveLength(1))
    await user.click(billing.getByRole('button', { name: 'Close billing' }))


    // -- The numbers reach the report and the patient's history ----------------
    await user.click(menu().getByRole('link', { name: 'Reports' }))
    const tile = async (label: string) => (await screen.findByText(label)).parentElement as HTMLElement
    expect(await tile("Today's appointments")).toHaveTextContent('1')
    expect(await tile('Completed consultations')).toHaveTextContent('1')
    expect(await tile('Total billed')).toHaveTextContent('₹600')
    expect(await tile('Amount collected')).toHaveTextContent('₹400')
    expect(await tile('Pending payments')).toHaveTextContent('₹200')

    await user.click(menu().getByRole('link', { name: 'Dashboard' }))
    expect(await screen.findByRole('link', { name: /Collected today/ })).toHaveTextContent('₹400')

    await user.click(menu().getByRole('link', { name: 'Patients' }))
    await user.click(await screen.findByRole('link', { name: 'Asha Synthetic' }))
    const history = await screen.findByRole('link', { name: /Synthetic diagnosis/ })
    expect(history).toHaveTextContent('1 medicine')
    expect(history).toHaveTextContent('Signed')

    // Every module was reached through the real HTTP layer.
    for (const call of [
      'POST /api/v1/auth/login', 'POST /api/v1/patients', 'POST /api/v1/appointments',
      'POST /api/v1/appointments/visit-2/check-in', 'POST /api/v1/prescriptions',
      'POST /api/v1/prescriptions/rx-3/sign', 'GET /api/v1/prescriptions/rx-3/pdf',
      'PUT /api/v1/appointments/visit-2/bill', 'POST /api/v1/appointments/visit-2/payments',
      'GET /api/v1/reports/summary',
      'GET /api/v1/notifications/provider', 'GET /api/v1/clinic',
    ]) {
      expect(api.calls).toContain(call)
    }
    // Nobody pressed "Complete": signing the prescription did it.
    expect(api.calls).not.toContain('POST /api/v1/appointments/visit-2/complete')
  }, 90_000)

  it('lets the owner rebrand the clinic, and the new name appears straight away', async () => {
    const user = userEvent.setup()
    renderApp('/settings/clinic')
    await signIn(user, OWNER.phone)

    const name = await screen.findByLabelText(/^Clinic name/)
    await user.clear(name)
    await user.type(name, 'Sunrise Synthetic Clinic')
    await user.type(screen.getByLabelText('Tagline'), 'Synthetic tagline')
    await user.click(screen.getByRole('button', { name: 'Save clinic profile' }))

    expect(await screen.findByText('Saved')).toBeInTheDocument()
    expect(api.state.clinic().name).toBe('Sunrise Synthetic Clinic')
    expect(api.state.clinic().letterheadTagline).toBe('Synthetic tagline')
    await waitFor(() => expect(screen.getByRole('link', { name: /Sunrise Synthetic Clinic/ })).toBeInTheDocument())
  })

  it('checks the clinic profile before sending it', async () => {
    const user = userEvent.setup()
    renderApp('/settings/clinic')
    await signIn(user, OWNER.phone)

    await user.clear(await screen.findByLabelText(/^Clinic name/))
    await user.clear(screen.getByLabelText(/^PIN code/))
    await user.type(screen.getByLabelText(/^PIN code/), '4110')
    await user.click(screen.getByRole('button', { name: 'Save clinic profile' }))

    expect(screen.getByText('Clinic name is required')).toBeInTheDocument()
    expect(screen.getByText('PIN code must be 6 digits')).toBeInTheDocument()
    expect(api.calls).not.toContain('PUT /api/v1/clinic')
  })

  it('accepts the test phone range only on a demo system', async () => {
    const user = userEvent.setup()
    const { unmount } = renderApp('/patients/new')
    await signIn(user, RECEPTIONIST.phone)
    await user.type(await screen.findByLabelText(/Full name/), 'Demo Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '0000000111')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'OTHER')
    await user.click(screen.getByRole('button', { name: 'Register patient' }))

    expect(await screen.findByText('Enter a valid 10-digit Indian mobile number')).toBeInTheDocument()
    expect(api.calls).not.toContain('POST /api/v1/patients')
    unmount()
    window.sessionStorage.clear()

    renderApp('/patients/new', { demoMode: true })
    await signIn(user, RECEPTIONIST.phone)
    await screen.findByText(/^Demo mode: this clinic's data is synthetic/)
    await user.type(await screen.findByLabelText(/Full name/), 'Demo Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '0000000111')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'OTHER')
    await user.click(screen.getByRole('button', { name: 'Register patient' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Demo Synthetic' })).toBeInTheDocument()
  })
})
