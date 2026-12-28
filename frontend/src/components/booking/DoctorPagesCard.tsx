import { useQuery } from '@tanstack/react-query'
import { Copy, ExternalLink, Printer } from 'lucide-react'
import QRCode from 'qrcode'
import { useState } from 'react'

import { ErrorState } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { printQrPoster } from '@/lib/qrPoster'
import { errorMessage } from '@/services/http'
import { doctorPagePath, getDoctorPages, type DoctorPageLink } from '@/services/onlineBooking'

/** Each doctor's own booking page: its address to share, and its QR code to print. */
export function DoctorPagesCard({ clinicName }: { clinicName: string }) {
  const pages = useQuery({
    queryKey: ['online-booking', 'doctor-pages'],
    queryFn: ({ signal }) => getDoctorPages(signal),
  })
  return (
    <Card className="mt-4">
      <CardHeader>
        <CardTitle>Doctors’ own pages</CardTitle>
      </CardHeader>
      <CardContent>
        <p className="text-sm text-muted-foreground">
          Patients see the doctor’s free times and book there. Share the link, or print the QR code.
        </p>
        {pages.isPending ? (
          <Skeleton className="mt-4 h-28" />
        ) : pages.isError ? (
          <ErrorState
            title="The pages could not be loaded"
            message={errorMessage(pages.error)}
            onRetry={() => void pages.refetch()}
          />
        ) : (
          <ul className="mt-2 divide-y divide-border">
            {pages.data.map((page) => (
              <DoctorRow key={page.doctorId} page={page} clinicName={clinicName} />
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  )
}

function DoctorRow({ page, clinicName }: { page: DoctorPageLink; clinicName: string }) {
  const [copied, setCopied] = useState(false)
  const url = window.location.origin + doctorPagePath(page.slug)
  // The code says where the patient came from, so bookings from a poster are counted as QR.
  const scanned = `${url}?from=qr`
  const qr = useQuery({
    queryKey: ['qr', scanned],
    queryFn: () => QRCode.toDataURL(scanned, { width: 720, margin: 2, errorCorrectionLevel: 'M' }),
    staleTime: Infinity,
  })
  return (
    <li className="flex gap-4 py-4">
      {qr.data ? (
        <img src={qr.data} alt={`QR code for ${page.fullName}`} className="size-24 shrink-0" />
      ) : (
        <Skeleton className="size-24 shrink-0" />
      )}
      <div className="min-w-0">
        <p className="font-medium">{page.fullName}</p>
        <a href={url} target="_blank" rel="noreferrer" className="break-all text-sm text-primary hover:underline">
          {url}
          <ExternalLink className="ml-1 inline size-3.5" aria-hidden="true" />
        </a>
        <div className="mt-3 flex flex-wrap gap-2">
          <Button
            size="sm"
            disabled={!qr.data}
            aria-label={`Print QR code for ${page.fullName}`}
            onClick={() =>
              qr.data &&
              printQrPoster({
                title: `${page.fullName} - book an appointment`,
                heading: page.fullName,
                subheading: clinicName,
                lead: 'Scan this code with your phone camera to book an appointment.',
                foot: 'Choose a time that suits you. No app is needed.',
                qrDataUrl: qr.data,
                alt: `QR code for ${page.fullName}`,
              })
            }
          >
            <Printer aria-hidden="true" />
            Print QR code
          </Button>
          <Button
            size="sm"
            variant="outline"
            aria-label={`Copy link for ${page.fullName}`}
            onClick={() => void navigator.clipboard.writeText(url).then(() => setCopied(true))}
          >
            <Copy aria-hidden="true" />
            {copied ? 'Copied' : 'Copy link'}
          </Button>
        </div>
      </div>
    </li>
  )
}
