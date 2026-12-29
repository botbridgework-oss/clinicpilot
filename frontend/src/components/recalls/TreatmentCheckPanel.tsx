import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { HeartPulse, Phone } from 'lucide-react'
import { Link } from 'react-router'

import { Alert } from '@/components/StateViews'
import { Badge } from '@/components/ui/badge'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { useAuth } from '@/hooks/useAuth'
import { formatDate, formatDateTime } from '@/lib/format'
import { formatPhone } from '@/lib/phone'
import { errorMessage } from '@/services/http'
import { getTreatmentChecks, markTreatmentCheckHandled, switchTreatmentChecks } from '@/services/treatmentChecks'

const QUERY_KEY = ['treatment-checks']

/**
 * "Did you get better?": patients who answered Same or Worse and still need a
 * call, how everyone answered, and the owner's switch.
 */
export function TreatmentCheckPanel() {
  const { user } = useAuth()
  const isOwner = user?.role === 'DOCTOR' && user.owner
  const queryClient = useQueryClient()
  const desk = useQuery({
    queryKey: QUERY_KEY,
    queryFn: ({ signal }) => getTreatmentChecks(signal),
    // Patients answer from their own phones.
    refetchInterval: 30_000,
    staleTime: 0,
  })
  const change = useMutation({
    mutationFn: switchTreatmentChecks,
    onSuccess: (saved) => queryClient.setQueryData(QUERY_KEY, saved),
  })
  const handled = useMutation({
    mutationFn: markTreatmentCheckHandled,
    onSettled: () => queryClient.invalidateQueries({ queryKey: QUERY_KEY }),
  })

  if (desk.isPending) return null
  if (desk.isError) {
    return (
      <div className="mb-5">
        <Alert title="The treatment check could not be loaded">{errorMessage(desk.error)}</Alert>
      </div>
    )
  }
  const { enabled, whatsappEnabled, counts, attention } = desk.data
  // Nothing to do here for staff of a clinic that does not use it.
  if (!enabled && attention.length === 0 && !isOwner) return null
  const failure = change.error ?? handled.error

  return (
    <Card className="mb-5">
      <CardHeader className="flex flex-row flex-wrap items-center justify-between gap-3">
        <CardTitle className="flex items-center gap-2">
          <HeartPulse className="size-5 text-primary" aria-hidden="true" />
          Did they get better?
        </CardTitle>
        {isOwner && (
          <Button
            variant={enabled ? 'outline' : 'default'}
            size="sm"
            disabled={change.isPending}
            onClick={() => change.mutate(!enabled)}
          >
            {enabled ? 'Switch off' : 'Switch on'}
          </Button>
        )}
      </CardHeader>
      <CardContent className="space-y-4">
        {failure && <Alert title="That did not work">{errorMessage(failure)}</Alert>}
        {enabled ? (
          <p className="text-sm text-muted-foreground">
            Last 30 days: <span className="tabular-nums">{counts.asked}</span> asked ·{' '}
            <span className="tabular-nums">{counts.better}</span> better ·{' '}
            <span className="tabular-nums">{counts.same}</span> same ·{' '}
            <span className="tabular-nums">{counts.worse}</span> worse
          </p>
        ) : (
          <p className="text-sm text-muted-foreground">
            Switched off. When it is on, patients who agreed to WhatsApp messages are asked how they feel the day after
            a course of 14 days or less ends. Anyone who answers Same or Worse appears here so you can call them.
          </p>
        )}
        {enabled && !whatsappEnabled && (
          <Alert tone="warning" title="WhatsApp is switched off on the server">
            Nobody is asked until it is switched on.
          </Alert>
        )}
        {attention.length > 0 && (
          <ul aria-label="Patients to call" className="divide-y divide-border rounded-md border border-border">
            {attention.map((row) => (
              <li key={row.id} className="flex flex-wrap items-center gap-x-3 gap-y-2 px-3 py-2.5 text-sm">
                <Badge variant={row.answer === 'WORSE' ? 'danger' : 'warning'}>
                  {row.answer === 'WORSE' ? 'Worse' : 'Same'}
                </Badge>
                <div className="min-w-0 flex-1">
                  <Link to={`/patients/${row.patientId}`} className="font-medium hover:underline">
                    {row.patientName}
                  </Link>
                  <span className="block text-muted-foreground">
                    {row.doctorName} · visit {formatDate(row.visitDate)} · answered {formatDateTime(row.answeredAt)}
                  </span>
                </div>
                <a href={`tel:${row.phone}`} className={buttonVariants({ variant: 'outline', size: 'sm' })}>
                  <Phone aria-hidden="true" />
                  {formatPhone(row.phone)}
                </a>
                <Button
                  size="sm"
                  disabled={handled.isPending}
                  aria-label={`Followed up: ${row.patientName}`}
                  onClick={() => handled.mutate(row.id)}
                >
                  Followed up
                </Button>
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  )
}
