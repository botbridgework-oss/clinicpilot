import { useQuery } from '@tanstack/react-query'
import { Clock, MapPin, Phone, Stethoscope } from 'lucide-react'
import { useEffect, type ReactNode } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'

import { BookingForm } from '@/components/booking/BookingForm'
import { HeartbeatLine } from '@/components/HeartbeatLine'
import { Alert } from '@/components/StateViews'
import { Skeleton } from '@/components/ui/skeleton'
import { PoweredBy } from '@/components/site/PoweredBy'
import { COMPANY } from '@/lib/company'
import { formatTime, WEEKDAY_SHORT } from '@/lib/datetime'
import { initials } from '@/lib/navigation'
import { formatPhone } from '@/lib/phone'
import { ApiError, errorMessage } from '@/services/http'
import { getDoctorPage, type DoctorPage as Doctor } from '@/services/onlineBooking'

/** /dr/{slug}: one doctor's public page, from "Find a doctor" or the doctor's own QR code. Patients book here. */
export function DoctorPage() {
  const { slug = '' } = useParams()
  const [params] = useSearchParams()
  const page = useQuery({
    queryKey: ['doctor-page', slug],
    queryFn: ({ signal }) => getDoctorPage(slug, signal),
    retry: false,
  })

  const name = page.data && `${page.data.fullName}, ${page.data.speciality ?? 'Doctor'} in ${page.data.city}`
  useEffect(() => {
    if (name) document.title = `${name}: book online | Clinisutra`
  }, [name])

  if (page.isPending) {
    return (
      <Frame>
        <div role="status" aria-label="Loading" className="grid gap-6 lg:grid-cols-[20rem_1fr]">
          <Skeleton className="h-72" />
          <Skeleton className="h-96" />
        </div>
      </Frame>
    )
  }
  if (page.isError) {
    const missing = page.error instanceof ApiError && page.error.status === 404
    return (
      <Frame>
        <Alert tone="warning" title={missing ? 'This doctor’s page is not available' : 'The page could not be loaded'}>
          {missing ? 'Please call the clinic to book, or look for another doctor.' : errorMessage(page.error)}
        </Alert>
      </Frame>
    )
  }
  const doctor = page.data
  return (
    <Frame>
      <div className="grid items-start gap-6 lg:grid-cols-[20rem_1fr]">
        <DoctorDetails doctor={doctor} />
        <section aria-labelledby="book-heading" className="min-w-0 rounded-2xl border border-border bg-card p-5 shadow-sm sm:p-7">
          <h2 id="book-heading" className="mb-4 text-xl font-semibold">
            Book an appointment
          </h2>
          <BookingForm
            token={doctor.bookingToken}
            doctors={[{ id: doctor.id, fullName: doctor.fullName, specialization: doctor.speciality }]}
            fromQr={params.get('from') === 'qr'}
            dayStrip
          />
        </section>
      </div>
    </Frame>
  )
}

function DoctorDetails({ doctor }: { doctor: Doctor }) {
  const address = [doctor.address, doctor.city, doctor.state, doctor.pincode].filter(Boolean).join(', ')
  const map = `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(`${doctor.clinicName}, ${address}`)}`
  return (
    <section aria-label="Doctor" className="overflow-hidden rounded-2xl border border-border bg-card p-5 pt-0 shadow-sm sm:p-7 sm:pt-0">
      <div aria-hidden="true" className="-mx-7 -mb-10 h-24 bg-brand-deep">
        <HeartbeatLine className="h-14 opacity-60" />
      </div>
      <span
        aria-hidden="true"
        className="relative flex size-20 items-center justify-center rounded-full border-4 border-card bg-primary text-2xl font-semibold text-white"
      >
        {initials(doctor.fullName)}
      </span>
      <h1 className="mt-4 text-2xl font-bold tracking-tight">{doctor.fullName}</h1>
      {doctor.speciality && <p className="mt-1 font-medium text-primary-hover">{doctor.speciality}</p>}
      {doctor.qualification && <p className="text-muted-foreground">{doctor.qualification}</p>}

      <h2 className="mt-6 border-t border-border pt-5 font-semibold">{doctor.clinicName}</h2>
      <ul className="mt-3 space-y-3 text-sm">
        <li className="flex gap-2.5">
          <MapPin className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden="true" />
          <span>
            {address}
            <a href={map} target="_blank" rel="noreferrer" className="mt-1 block font-medium text-primary hover:underline">
              Get directions
            </a>
          </span>
        </li>
        {doctor.hours.length > 0 && (
          <li className="flex gap-2.5">
            <Clock className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden="true" />
            <ul className="space-y-1">
              {openingHours(doctor.hours).map(({ days, times }) => (
                <li key={days}>
                  <span className="font-medium">{days}</span> {times}
                </li>
              ))}
            </ul>
          </li>
        )}
      </ul>
      <a
        href={`tel:${doctor.clinicPhone}`}
        className="mt-5 flex h-11 items-center justify-center gap-2 rounded-md border border-input font-medium hover:bg-muted"
      >
        <Phone className="size-4" aria-hidden="true" />
        Call {formatPhone(doctor.clinicPhone)}
      </a>
    </section>
  )
}

/** Days in a row with the same hours on one line: "Mon–Sat 10:00 AM – 1:00 PM". */
export function openingHours(hours: Doctor['hours']): { days: string; times: string }[] {
  const lines: { from: number; to: number; times: string }[] = []
  for (let weekday = 1; weekday <= 7; weekday++) {
    const times = hours
      .filter((session) => session.weekday === weekday)
      .map((session) => `${formatTime(session.startTime)} – ${formatTime(session.endTime)}`)
      .join(', ')
    if (!times) continue
    const last = lines.at(-1)
    if (last && last.to === weekday - 1 && last.times === times) last.to = weekday
    else lines.push({ from: weekday, to: weekday, times })
  }
  return lines.map(({ from, to, times }) => ({
    days: from === to ? WEEKDAY_SHORT[from - 1] : `${WEEKDAY_SHORT[from - 1]}–${WEEKDAY_SHORT[to - 1]}`,
    times,
  }))
}

/** For patients: the way to other doctors, with only a small line about the product for other clinics. */
function Frame({ children }: { children: ReactNode }) {
  return (
    <div className="flex min-h-dvh flex-col bg-background">
      <header className="border-b border-border bg-card">
        <div className="mx-auto flex h-16 max-w-6xl items-center justify-between px-4 sm:px-8">
          <Link to="/find-a-doctor" className="flex items-center gap-2.5 text-lg font-semibold">
            <span className="flex size-9 items-center justify-center rounded-lg bg-primary text-white">
              <Stethoscope className="size-5" aria-hidden="true" />
            </span>
            {COMPANY.name}
          </Link>
          <Link to="/find-a-doctor" className="text-sm font-medium text-primary hover:underline">
            Find a doctor
          </Link>
        </div>
      </header>
      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-6 sm:px-8 sm:py-10">{children}</main>
      <footer className="border-t border-border px-4 py-6 text-center text-sm text-muted-foreground">
        <p className="mb-2">In an emergency, call 112 or go to the nearest hospital.</p>
        <PoweredBy />
      </footer>
    </div>
  )
}
