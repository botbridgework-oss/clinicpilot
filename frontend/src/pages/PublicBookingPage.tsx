import { useQuery } from '@tanstack/react-query'
import { useParams, useSearchParams } from 'react-router'

import { BookingForm } from '@/components/booking/BookingForm'
import { PublicShell } from '@/components/booking/PublicShell'
import { Alert } from '@/components/StateViews'
import { Card, CardContent } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { formatPhone } from '@/lib/phone'
import { ApiError, errorMessage } from '@/services/http'
import { getBookingPage } from '@/services/onlineBooking'

/**
 * Booking by the patient, from the clinic's QR code or link. Public: there is
 * no sign-in.
 */
export function PublicBookingPage() {
  const { token = '' } = useParams()
  const [searchParams] = useSearchParams()
  const page = useQuery({
    queryKey: ['public-booking', token],
    queryFn: ({ signal }) => getBookingPage(token, signal),
    retry: false,
  })

  if (page.isPending) {
    return (
      <PublicShell title="Book an appointment">
        <div role="status" aria-label="Loading">
          <Skeleton className="h-64" />
        </div>
      </PublicShell>
    )
  }
  if (page.isError) {
    const notInUse = page.error instanceof ApiError && page.error.status === 404
    return (
      <PublicShell title="Book an appointment">
        <Alert tone="warning" title={notInUse ? 'Online booking is not available' : 'The page could not be loaded'}>
          {notInUse ? 'Please call the clinic to book.' : errorMessage(page.error)}
        </Alert>
      </PublicShell>
    )
  }

  return (
    <PublicShell title={page.data.clinicName} subtitle="Book an appointment">
      <Card>
        <CardContent className="py-6">
          <BookingForm
            token={token}
            doctors={page.data.doctors}
            initialDoctorId={searchParams.get('doctor') ?? ''}
            fromQr={searchParams.get('from') === 'qr'}
          />
        </CardContent>
      </Card>
      <p className="mt-4 text-center text-sm text-muted-foreground">
        Need help? Call{' '}
        <a className="font-medium underline" href={`tel:${page.data.clinicPhone}`}>
          {formatPhone(page.data.clinicPhone)}
        </a>
      </p>
    </PublicShell>
  )
}
