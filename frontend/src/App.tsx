import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router'

import { SiteLayout } from '@/components/site/SiteLayout'
import { useAuth } from '@/hooks/useAuth'
import { PageTitle } from '@/components/PageTitle'
import { AppLayout } from '@/layouts/AppLayout'
import { PRIVACY, SHOW_LEGAL, TERMS } from '@/lib/legal'
import { canOpen } from '@/lib/navigation'
import { AppointmentsPage } from '@/pages/AppointmentsPage'
import { BookAppointmentPage } from '@/pages/BookAppointmentPage'
import { ClinicSettingsPage } from '@/pages/ClinicSettingsPage'
import { ContactPage } from '@/pages/ContactPage'
import { DashboardPage } from '@/pages/DashboardPage'
import { DemoPage } from '@/pages/DemoPage'
import { DoctorPage } from '@/pages/DoctorPage'
import { FeaturesPage } from '@/pages/FeaturesPage'
import { FeelingPage } from '@/pages/FeelingPage'
import { FindDoctorPage } from '@/pages/FindDoctorPage'
import { ForgotPasswordPage } from '@/pages/ForgotPasswordPage'
import { LegalPage } from '@/pages/LegalPage'
import { LoginPage } from '@/pages/LoginPage'
import { ManageBookingPage } from '@/pages/ManageBookingPage'
import { MessagesPage } from '@/pages/MessagesPage'
import { PatientDetailsPage } from '@/pages/PatientDetailsPage'
import { PatientEditPage, PatientRegisterPage } from '@/pages/PatientFormPage'
import { PatientListPage } from '@/pages/PatientListPage'
import { PrescriptionPage, VisitPrescriptionPage } from '@/pages/PrescriptionPage'
import { PublicBookingPage } from '@/pages/PublicBookingPage'
import { QrRegistrationPage } from '@/pages/QrRegistrationPage'
import { QueuePage } from '@/pages/QueuePage'
import { RecallsPage } from '@/pages/RecallsPage'
import { SelfRegistrationPage } from '@/pages/SelfRegistrationPage'
import { RegisterClinicPage } from '@/pages/RegisterClinicPage'
import { ReportsPage } from '@/pages/ReportsPage'
import { StaffPage } from '@/pages/StaffPage'
import { WorkingHoursPage } from '@/pages/WorkingHoursPage'

export function App() {
  return (
    <>
    <PageTitle />
    <Routes>
      {/* The public website: sign-in, a doctor registering a new clinic, and what we do. */}
      <Route element={<SiteLayout />}>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register-clinic" element={<RegisterClinicPage />} />
        <Route path="/features" element={<FeaturesPage />} />
        <Route path="/demo" element={<DemoPage />} />
        <Route path="/find-a-doctor" element={<FindDoctorPage />} />
        <Route path="/contact" element={<ContactPage />} />
        <Route path="/forgot-password" element={<ForgotPasswordPage />} />
        {SHOW_LEGAL && (
          <>
            <Route path="/privacy" element={<LegalPage title="Privacy policy" text="What we record, why, and who can see it." parts={PRIVACY} />} />
            <Route path="/terms" element={<LegalPage title="Terms of use" text="What clinics can expect from us, and we from them." parts={TERMS} />} />
          </>
        )}
      </Route>
      {/* Public: what a patient's phone opens from the clinic's QR code. */}
      <Route path="/register/:token" element={<SelfRegistrationPage />} />
      {/* Public: booking on the same token, and the private page of one booking. */}
      <Route path="/dr/:slug" element={<DoctorPage />} />
      <Route path="/book/:token" element={<PublicBookingPage />} />
      <Route path="/booking/:manageToken" element={<ManageBookingPage />} />
      {/* Public: "how are you feeling?", from the patient's WhatsApp message. */}
      <Route path="/feeling/:token" element={<FeelingPage />} />
      <Route element={<RequireAuth />}>
        <Route element={<AppLayout />}>
          <Route index element={<DashboardPage />} />
          <Route path="/queue" element={<QueuePage />} />
          <Route path="/appointments" element={<AppointmentsPage />} />
          <Route path="/appointments/new" element={<BookAppointmentPage />} />
          <Route path="/appointments/:appointmentId/prescription" element={<VisitPrescriptionPage />} />
          <Route path="/prescriptions/:id" element={<PrescriptionPage />} />
          <Route path="/patients" element={<PatientListPage />} />
          <Route path="/patients/new" element={<PatientRegisterPage />} />
          <Route path="/patients/qr" element={<QrRegistrationPage />} />
          <Route path="/patients/:id" element={<PatientDetailsPage />} />
          <Route path="/patients/:id/edit" element={<PatientEditPage />} />
          <Route path="/recalls" element={<RecallsPage />} />
          <Route path="/messages" element={<MessagesPage />} />
          <Route path="/reports" element={<ReportsPage />} />
          <Route element={<RequireSettingsAccess />}>
            <Route path="/settings/clinic" element={<ClinicSettingsPage />} />
            <Route path="/settings/hours" element={<WorkingHoursPage />} />
            <Route path="/settings/staff" element={<StaffPage />} />
          </Route>
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
    </>
  )
}

/** Sends signed-out visitors to the login page and remembers where they were going. */
function RequireAuth() {
  const { user, sessionEnd } = useAuth()
  const location = useLocation()
  if (!user) {
    // After an explicit sign-out the next person starts fresh; they are not
    // sent to whatever page the previous person had open.
    const state = sessionEnd === 'signed-out' ? null : { from: location.pathname + location.search }
    return <Navigate to="/login" replace state={state} />
  }
  return <Outlet />
}

/**
 * Settings pages are for doctors, and staff management for the clinic owner.
 * Anyone else who types the address is
 * taken to the dashboard; the server would refuse their changes anyway.
 */
function RequireSettingsAccess() {
  const { user } = useAuth()
  const location = useLocation()
  if (!user || !canOpen(location.pathname, user.role, user.owner)) {
    return <Navigate to="/" replace />
  }
  return <Outlet />
}
