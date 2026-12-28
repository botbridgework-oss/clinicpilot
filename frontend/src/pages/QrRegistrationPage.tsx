import { Copy, Printer, QrCode } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import QRCode from 'qrcode'
import { useEffect, useState } from 'react'

import { BookingSettingsCard } from '@/components/booking/BookingSettingsCard'
import { PageHeader } from '@/components/PageHeader'
import { Alert, EmptyState, ErrorState } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { ConfirmDialog } from '@/components/ui/dialog'
import { Skeleton } from '@/components/ui/skeleton'
import { useAuth } from '@/hooks/useAuth'
import { useClinic } from '@/hooks/useClinic'
import {
  useCreateRegistrationLink,
  useRegistrationLink,
  useRemoveRegistrationLink,
} from '@/hooks/useSelfRegistration'
import { errorMessage } from '@/services/http'
import { getBookingSettings } from '@/services/onlineBooking'
import { registrationUrl } from '@/services/selfRegistration'

/** True when the address only works on this computer, so a patient's phone cannot open it. */
export function isLocalOnly(hostname: string): boolean {
  return hostname === 'localhost' || hostname === '127.0.0.1' || hostname === '[::1]'
}

/** Opens a plain page with the clinic's name and the code, and prints it. */
function printPoster(clinicName: string, qrDataUrl: string, booking: boolean) {
  const poster = window.open('', '_blank', 'width=600,height=800')
  if (!poster) return
  const doc = poster.document
  doc.title = `${clinicName} - patient registration`
  doc.body.style.cssText = 'font-family: system-ui, sans-serif; text-align: center; padding: 48px 24px;'
  const heading = doc.createElement('h1')
  heading.textContent = clinicName
  const lead = doc.createElement('p')
  lead.textContent = booking
    ? 'Scan this code with your phone camera to book an appointment or register.'
    : 'New patient? Scan this code with your phone camera to register.'
  lead.style.fontSize = '20px'
  const image = doc.createElement('img')
  image.src = qrDataUrl
  image.alt = 'Registration QR code'
  image.style.cssText = 'width: 360px; height: 360px; margin: 24px auto; display: block;'
  const foot = doc.createElement('p')
  foot.textContent = booking
    ? 'Registering at the clinic? Tell the front desk your name.'
    : 'Then tell the front desk your name.'
  foot.style.fontSize = '18px'
  doc.body.append(heading, lead, image, foot)
  image.onload = () => {
    poster.focus()
    poster.print()
  }
}

/**
 * The clinic's registration QR code. Any member of staff can show or print
 * it; only the clinic owner can switch it on or off or replace it.
 */
export function QrRegistrationPage() {
  const { user } = useAuth()
  const clinic = useClinic()
  const link = useRegistrationLink()
  const bookingSettings = useQuery({
    queryKey: ['online-booking', 'settings'],
    queryFn: ({ signal }) => getBookingSettings(signal),
  })
  const create = useCreateRegistrationLink()
  const remove = useRemoveRegistrationLink()
  const isOwner = user?.role === 'DOCTOR' && user.owner
  const [confirming, setConfirming] = useState<'replace' | 'off' | null>(null)
  const [qr, setQr] = useState<string | null>(null)
  const [copied, setCopied] = useState(false)

  const token = link.data?.token ?? null
  const url = token ? registrationUrl(token) : null

  useEffect(() => {
    let current = true
    setQr(null)
    setCopied(false)
    if (url) {
      void QRCode.toDataURL(url, { width: 720, margin: 2, errorCorrectionLevel: 'M' }).then((dataUrl) => {
        if (current) setQr(dataUrl)
      })
    }
    return () => {
      current = false
    }
  }, [url])

  const failure = create.error ?? remove.error

  return (
    <div className="mx-auto max-w-2xl">
      <PageHeader
        title="Patient QR code"
        description="Patients scan this code with their phone and fill in their own details. Nothing becomes a patient record until the front desk confirms it."
        back={{ to: '/patients', label: 'Patients' }}
      />

      {failure && (
        <div className="mb-4">
          <Alert title="That did not work">{errorMessage(failure)}</Alert>
        </div>
      )}

      <Card>
        {link.isPending ? (
          <div role="status" aria-label="Loading the QR code" className="p-6">
            <Skeleton className="mx-auto size-64" />
          </div>
        ) : link.isError ? (
          <ErrorState
            title="The QR code could not be loaded"
            message={errorMessage(link.error)}
            onRetry={() => void link.refetch()}
          />
        ) : !url ? (
          <EmptyState
            icon={QrCode}
            title="QR registration is switched off"
            description={
              isOwner
                ? 'Switch it on to get a QR code for the front desk.'
                : 'Only the clinic owner can switch it on.'
            }
            action={
              isOwner ? (
                <Button onClick={() => create.mutate()} disabled={create.isPending}>
                  {create.isPending ? 'Switching on…' : 'Switch on QR registration'}
                </Button>
              ) : undefined
            }
          />
        ) : (
          <CardContent className="flex flex-col items-center py-6 text-center">
            {isLocalOnly(window.location.hostname) && (
              <div className="mb-4 w-full text-left">
                <Alert tone="warning" title="This code only works on this computer for now">
                  The app is running at {window.location.host}, which a patient&apos;s phone cannot reach. The code
                  will work for patients once the app is hosted on a public address; print it from there.
                </Alert>
              </div>
            )}
            {qr ? (
              <img src={qr} alt="Registration QR code" className="size-64" />
            ) : (
              <Skeleton className="size-64" />
            )}
            <p className="mt-4 break-all rounded-md bg-muted px-3 py-2 font-mono text-xs">{url}</p>
            <div className="mt-4 flex flex-wrap justify-center gap-2">
              <Button
                disabled={!qr}
                onClick={() => qr && printPoster(clinic.data?.name ?? user?.clinicName ?? 'Clinic', qr, bookingSettings.data?.enabled ?? false)}
              >
                <Printer aria-hidden="true" />
                Print poster
              </Button>
              <Button
                variant="outline"
                onClick={() => void navigator.clipboard.writeText(url).then(() => setCopied(true))}
              >
                <Copy aria-hidden="true" />
                {copied ? 'Copied' : 'Copy link'}
              </Button>
            </div>
            {isOwner && (
              <div className="mt-6 flex flex-wrap justify-center gap-2 border-t border-border pt-4">
                <Button variant="outline" size="sm" onClick={() => setConfirming('replace')}>
                  Replace code
                </Button>
                <Button variant="outline" size="sm" onClick={() => setConfirming('off')}>
                  Switch off
                </Button>
              </div>
            )}
          </CardContent>
        )}
      </Card>

      {token && <BookingSettingsCard token={token} settings={bookingSettings} isOwner={isOwner} />}

      {confirming === 'replace' && (
        <ConfirmDialog
          title="Replace the QR code?"
          body="Every printed copy of the current code, and the online booking link, will stop working. You will need to print the new one."
          confirmLabel="Replace code"
          cancelLabel="Keep current code"
          destructive
          busy={create.isPending}
          onCancel={() => setConfirming(null)}
          onConfirm={() => create.mutate(undefined, { onSettled: () => setConfirming(null) })}
        />
      )}
      {confirming === 'off' && (
        <ConfirmDialog
          title="Switch off QR registration?"
          body="The current code and online booking will stop working. Appointments already booked and requests already waiting at the desk are kept."
          confirmLabel="Switch off"
          cancelLabel="Keep it on"
          destructive
          busy={remove.isPending}
          onCancel={() => setConfirming(null)}
          onConfirm={() => remove.mutate(undefined, { onSettled: () => setConfirming(null) })}
        />
      )}
    </div>
  )
}
