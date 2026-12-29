import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, Frown, Meh, Phone, Smile } from 'lucide-react'
import { Link, useParams } from 'react-router'

import { PublicShell } from '@/components/booking/PublicShell'
import { Alert } from '@/components/StateViews'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { formatPhone } from '@/lib/phone'
import { ApiError, errorMessage } from '@/services/http'
import { getFeelingPage, sendFeeling, type TreatmentAnswer } from '@/services/treatmentChecks'

const CHOICES: { answer: TreatmentAnswer; label: string; icon: typeof Smile; color: string }[] = [
  { answer: 'BETTER', label: 'Better', icon: Smile, color: 'text-success' },
  { answer: 'SAME', label: 'Same', icon: Meh, color: 'text-warning' },
  { answer: 'WORSE', label: 'Worse', icon: Frown, color: 'text-destructive' },
]

/**
 * What a patient's private WhatsApp link opens after their treatment: one
 * question, three answers. It never shows who they are or what they were
 * treated for, and it gives no medical advice.
 */
export function FeelingPage() {
  const { token = '' } = useParams()
  const queryClient = useQueryClient()
  const queryKey = ['feeling', token]
  const page = useQuery({
    queryKey,
    queryFn: ({ signal }) => getFeelingPage(token, signal),
    retry: false,
    staleTime: 0,
  })
  const send = useMutation({
    mutationFn: (answer: TreatmentAnswer) => sendFeeling(token, answer),
    onSuccess: (saved) => queryClient.setQueryData(queryKey, saved),
  })

  if (page.isPending) {
    return (
      <PublicShell title="How are you feeling?">
        <div role="status" aria-label="Loading">
          <Skeleton className="h-48" />
        </div>
      </PublicShell>
    )
  }
  if (page.isError) {
    const unknown = page.error instanceof ApiError && page.error.status === 404
    return (
      <PublicShell title="How are you feeling?">
        <Alert tone="warning" title={unknown ? 'This link is not valid' : 'The page could not be loaded'}>
          {unknown ? 'Please call the clinic.' : errorMessage(page.error)}
        </Alert>
      </PublicShell>
    )
  }

  const { clinicName, clinicPhone, answer, open, bookingToken } = page.data
  const needsHelp = answer !== 'BETTER'
  return (
    <PublicShell title={clinicName} subtitle="After your treatment">
      <Card>
        <CardContent className="space-y-5 py-6">
          {send.isError && <Alert title="Your answer was not sent">{errorMessage(send.error)}</Alert>}
          {open ? (
            <>
              <h2 className="text-center text-lg font-semibold">How are you feeling now?</h2>
              <div className="grid grid-cols-3 gap-3">
                {CHOICES.map((choice) => (
                  <Button
                    key={choice.answer}
                    variant="outline"
                    className="h-auto flex-col gap-2 py-5 text-base [&_svg]:size-10"
                    disabled={send.isPending}
                    onClick={() => send.mutate(choice.answer)}
                  >
                    <choice.icon className={choice.color} aria-hidden="true" />
                    {choice.label}
                  </Button>
                ))}
              </div>
            </>
          ) : answer ? (
            <div role="status" className="flex flex-col items-center text-center">
              <CheckCircle2 className="size-12 text-success" aria-hidden="true" />
              <p className="mt-3 text-lg font-semibold">
                {answer === 'BETTER' ? 'Good to hear. Thank you!' : 'Thank you. The clinic can see your answer.'}
              </p>
              <p className="mt-1 text-sm text-muted-foreground">
                {answer === 'BETTER'
                  ? 'If anything changes, please call the clinic.'
                  : 'Do not wait for a call if you are worried. Call the clinic or book a visit.'}
              </p>
            </div>
          ) : (
            <p className="text-center text-sm">This question has closed. If you are not well, please call the clinic.</p>
          )}
          {!open && (
            <div className="flex flex-col gap-2">
              <a href={`tel:${clinicPhone}`} className={buttonVariants({ variant: needsHelp ? 'default' : 'outline' })}>
                <Phone aria-hidden="true" />
                Call {formatPhone(clinicPhone)}
              </a>
              {needsHelp && bookingToken && (
                <Link to={`/book/${bookingToken}`} className={buttonVariants({ variant: 'outline' })}>
                  Book a visit
                </Link>
              )}
            </div>
          )}
          <p className="text-center text-sm text-muted-foreground">In an emergency, call 112.</p>
        </CardContent>
      </Card>
    </PublicShell>
  )
}
