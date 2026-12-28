import { useMutation, useQueryClient, type UseQueryResult } from '@tanstack/react-query'
import { Copy } from 'lucide-react'
import { useState } from 'react'

import { Alert } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Field } from '@/components/ui/field'
import { Select } from '@/components/ui/input'
import { errorMessage } from '@/services/http'
import { bookingUrl, saveBookingSettings, type BookingSettings } from '@/services/onlineBooking'

const DAYS = [7, 14, 30, 60, 90]
const NOTICE = [
  { minutes: 0, label: 'None' },
  { minutes: 30, label: '30 minutes' },
  { minutes: 60, label: '1 hour' },
  { minutes: 120, label: '2 hours' },
  { minutes: 240, label: '4 hours' },
  { minutes: 1440, label: '1 day' },
]

/** Online booking on the clinic's QR link: the address, and the owner's switch and limits. */
export function BookingSettingsCard({
  token,
  settings,
  isOwner,
}: {
  token: string
  settings: UseQueryResult<BookingSettings>
  isOwner: boolean
}) {
  const queryClient = useQueryClient()
  const [copied, setCopied] = useState(false)
  const save = useMutation({
    mutationFn: saveBookingSettings,
    onSuccess: (saved) => queryClient.setQueryData(['online-booking', 'settings'], saved),
  })
  if (settings.isPending) return null
  const url = bookingUrl(token)
  const current = settings.data

  return (
    <Card className="mt-4">
      <CardHeader>
        <CardTitle>Online booking</CardTitle>
      </CardHeader>
      <CardContent className="space-y-4">
        {(settings.isError || save.isError) && (
          <Alert title="That did not work">{errorMessage(settings.error ?? save.error)}</Alert>
        )}
        {current && (
          <>
            <p className="text-sm text-muted-foreground">
              {current.enabled
                ? 'Patients can book a free time from the QR code above or from this link. Bookings appear on the dashboard.'
                : 'Switched off. When it is on, patients who scan the QR code above can also book a free time.'}
            </p>
            {current.enabled && (
              <div className="flex flex-wrap items-center gap-2">
                <p className="min-w-0 flex-1 break-all rounded-md bg-muted px-3 py-2 font-mono text-xs">{url}</p>
                <Button
                  variant="outline"
                  size="sm"
                  aria-label="Copy booking link"
                  onClick={() => void navigator.clipboard.writeText(url).then(() => setCopied(true))}
                >
                  <Copy aria-hidden="true" />
                  {copied ? 'Copied' : 'Copy'}
                </Button>
              </div>
            )}
            {isOwner && current.enabled && (
              <div className="grid gap-3 sm:grid-cols-2">
                <Field label="How far ahead">
                  {(props) => (
                    <Select
                      {...props}
                      disabled={save.isPending}
                      value={current.maxDaysAhead}
                      onChange={(event) => save.mutate({ ...current, maxDaysAhead: Number(event.target.value) })}
                    >
                      {DAYS.map((days) => (
                        <option key={days} value={days}>
                          {days} days
                        </option>
                      ))}
                    </Select>
                  )}
                </Field>
                <Field label="Shortest notice">
                  {(props) => (
                    <Select
                      {...props}
                      disabled={save.isPending}
                      value={current.minNoticeMinutes}
                      onChange={(event) => save.mutate({ ...current, minNoticeMinutes: Number(event.target.value) })}
                    >
                      {NOTICE.map((option) => (
                        <option key={option.minutes} value={option.minutes}>
                          {option.label}
                        </option>
                      ))}
                    </Select>
                  )}
                </Field>
              </div>
            )}
            {isOwner && current.enabled && (
              <label className="flex items-start gap-3 text-sm">
                <input
                  type="checkbox"
                  className="mt-0.5 size-4 accent-primary"
                  disabled={save.isPending}
                  checked={current.listed}
                  onChange={(event) => save.mutate({ ...current, listed: event.target.checked })}
                />
                <span>
                  <span className="block font-medium">Show our doctors on “Find a doctor”</span>
                  <span className="block text-muted-foreground">
                    Anyone on the internet can then see your doctors’ names, qualifications and speciality, your clinic’s
                    name, address, phone and hours. Each doctor also gets their own booking page and QR code.
                  </span>
                </span>
              </label>
            )}
            {isOwner ? (
              <Button
                variant={current.enabled ? 'outline' : 'default'}
                size="sm"
                disabled={save.isPending}
                onClick={() => save.mutate({ ...current, enabled: !current.enabled })}
              >
                {current.enabled ? 'Switch off online booking' : 'Switch on online booking'}
              </Button>
            ) : (
              !current.enabled && (
                <p className="text-sm text-muted-foreground">Only the clinic owner can switch it on.</p>
              )
            )}
          </>
        )}
      </CardContent>
    </Card>
  )
}
