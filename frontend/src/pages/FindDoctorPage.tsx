import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Baby, MapPin, ScanFace, Search, Smile, Stethoscope } from 'lucide-react'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'

import { Alert } from '@/components/StateViews'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useDebouncedValue } from '@/hooks/useDebouncedValue'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'
import { doctorPagePath, findDoctors, type ListedDoctor } from '@/services/onlineBooking'

/** The ids are the server's; it knows the different ways clinics write each one. */
const SPECIALITIES = [
  { id: 'general-physician', label: 'General Physician', icon: Stethoscope },
  { id: 'dentist', label: 'Dentist', icon: Smile },
  { id: 'pediatrician', label: 'Pediatrician', icon: Baby },
  { id: 'dermatologist', label: 'Dermatologist', icon: ScanFace },
]

/** /find-a-doctor: patients search the clinics that chose to be listed, and go on to book. */
export function FindDoctorPage() {
  const [text, setText] = useState('')
  const wanted = useDebouncedValue(text.trim(), 300)
  // Kept in the address, so a list such as "dentists" can be shared and Back works.
  const [params, setParams] = useSearchParams()
  const chosen = SPECIALITIES.find(({ id }) => id === params.get('speciality'))
  const speciality = chosen?.id ?? ''
  const found = useQuery({
    queryKey: ['find-doctor', speciality, wanted],
    queryFn: ({ signal }) => findDoctors(wanted, speciality, signal),
    placeholderData: keepPreviousData,
  })

  return (
    <main className="flex-1">
      <div className="bg-background px-4 py-12 text-center sm:px-8 sm:py-16">
        <h1 className="mx-auto max-w-3xl text-4xl font-bold leading-[1.1] tracking-tight text-balance sm:text-5xl">
          Find a doctor, <em className="font-serif font-normal text-primary">pick a time</em>
        </h1>
        <p className="mx-auto mt-4 max-w-xl leading-relaxed text-muted-foreground text-balance sm:text-lg">
          Book straight with the clinic. You don’t need an account.
        </p>
        <div className="relative mx-auto mt-8 max-w-2xl">
          <Search className="absolute left-4 top-1/2 size-5 -translate-y-1/2 text-muted-foreground" aria-hidden="true" />
          <Input
            type="search"
            aria-label="Search doctors"
            placeholder="Doctor, speciality or city"
            maxLength={100}
            className="h-14 rounded-xl pl-12 text-base shadow-sm sm:text-base"
            value={text}
            onChange={(event) => setText(event.target.value)}
          />
        </div>
        <ul aria-label="Specialities" className="mt-5 flex flex-wrap justify-center gap-2 sm:gap-3">
          {SPECIALITIES.map(({ id, label, icon: Icon }) => (
            <li key={id}>
              <button
                type="button"
                aria-pressed={id === speciality}
                onClick={() => setParams(id === speciality ? {} : { speciality: id }, { preventScrollReset: true })}
                className={cn(
                  'flex min-h-11 items-center gap-2 rounded-full border px-4 text-sm font-medium transition-colors',
                  id === speciality
                    ? 'border-primary bg-primary text-white'
                    : 'border-border bg-card hover:border-primary hover:text-primary-hover',
                )}
              >
                <Icon className="size-4" aria-hidden="true" />
                {label}
              </button>
            </li>
          ))}
        </ul>
      </div>

      <section aria-label="Doctors" className="mx-auto max-w-4xl px-4 py-10 sm:px-8 sm:py-14">
        {found.isPending ? (
          <div role="status" aria-label="Loading" className="space-y-4">
            <Skeleton className="h-28" />
            <Skeleton className="h-28" />
          </div>
        ) : found.isError ? (
          <Alert title="The doctors could not be loaded">{errorMessage(found.error)}</Alert>
        ) : found.data.length === 0 ? (
          <NothingFound speciality={chosen?.label} searched={wanted !== ''} />
        ) : (
          <>
            <h2 className="mb-4 text-xl font-semibold">
              {chosen?.label ?? 'All doctors'}{' '}
              <span className="font-normal text-muted-foreground">({found.data.length})</span>
            </h2>
            <ul className="divide-y divide-border border-y border-border">
              {found.data.map((doctor) => (
                <DoctorRow key={doctor.id} doctor={doctor} />
              ))}
            </ul>
          </>
        )}
        <p className="mt-10 text-sm text-muted-foreground">
          In an emergency, call 112 or go to the nearest hospital. Clinics enter their own details here.
        </p>
      </section>
    </main>
  )
}

function DoctorRow({ doctor }: { doctor: ListedDoctor }) {
  return (
    <li className="flex flex-col gap-4 py-6 sm:flex-row sm:items-center sm:justify-between">
      <div className="min-w-0">
        <h3 className="text-lg font-semibold">
          <Link to={doctorPagePath(doctor.slug)} className="hover:underline">
            {doctor.fullName}
          </Link>
        </h3>
        <p className="text-muted-foreground">
          {[doctor.speciality, doctor.qualification].filter(Boolean).join(' · ')}
        </p>
        <p className="mt-2 font-medium">{doctor.clinicName}</p>
        <p className="mt-0.5 flex gap-1.5 text-sm text-muted-foreground">
          <MapPin className="mt-0.5 size-4 shrink-0" aria-hidden="true" />
          {[doctor.address, doctor.city, doctor.state].filter(Boolean).join(', ')}
        </p>
      </div>
      <Link
        to={doctorPagePath(doctor.slug)}
        aria-label={`Book with ${doctor.fullName}`}
        className="inline-flex h-11 shrink-0 items-center justify-center rounded-md bg-primary px-6 font-semibold text-white hover:bg-primary-hover"
      >
        Book a time
      </Link>
    </li>
  )
}

function NothingFound({ speciality, searched }: { speciality?: string; searched: boolean }) {
  return (
    <div className="text-center">
      <h2 className="text-xl font-semibold">{searched ? 'No doctor matches that' : speciality ? `No ${speciality} is listed yet` : 'No clinics are listed yet'}</h2>
      <p className="mx-auto mt-2 max-w-md text-muted-foreground">
        {searched
          ? speciality
            ? `Only doctors under ${speciality} are being searched. Click it again to search everyone.`
            : 'Try fewer words, or only the city.'
          : 'If your clinic gave you a QR code or a booking link, use that to book.'}
      </p>
      {!searched && (
        <p className="mt-4 text-sm text-muted-foreground">
          Are you a doctor?{' '}
          <Link to="/register-clinic" className="font-medium text-primary hover:underline">
            Register your clinic
          </Link>
        </p>
      )}
    </div>
  )
}
