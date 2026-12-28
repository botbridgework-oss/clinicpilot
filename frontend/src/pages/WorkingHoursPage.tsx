import { Loader2, Plus, Trash2 } from 'lucide-react'
import { useEffect, useState } from 'react'

import { PageHeader } from '@/components/PageHeader'
import { Alert, ErrorState } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Input, Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useDoctors, useReplaceSchedule, useSchedule } from '@/hooks/useAppointments'
import { useAuth } from '@/hooks/useAuth'
import { toTimeInputValue, WEEKDAY_NAMES } from '@/lib/datetime'
import { ApiError, errorMessage } from '@/services/http'
import type { ScheduleSession } from '@/services/appointments'

const SLOT_LENGTHS = [5, 10, 15, 20, 30, 45, 60]

interface SessionRow {
  key: number
  weekday: number
  startTime: string
  endTime: string
  slotMinutes: number
}

let nextKey = 1

function toRows(sessions: ScheduleSession[]): SessionRow[] {
  return sessions.map((session) => ({
    key: nextKey++,
    weekday: session.weekday,
    startTime: toTimeInputValue(session.startTime),
    endTime: toTimeInputValue(session.endTime),
    slotMinutes: session.slotMinutes,
  }))
}

/** Returns a message for the first problem found, or null. The backend checks again. */
export function validateSessions(rows: Omit<SessionRow, 'key'>[]): string | null {
  for (const row of rows) {
    const day = WEEKDAY_NAMES[row.weekday - 1]
    if (!row.startTime || !row.endTime) return `${day}: enter a start and an end time.`
    if (row.endTime <= row.startTime) return `${day}: the end time must be after the start time.`
  }
  for (let weekday = 1; weekday <= 7; weekday++) {
    const day = rows.filter((row) => row.weekday === weekday).sort((a, b) => a.startTime.localeCompare(b.startTime))
    for (let index = 1; index < day.length; index++) {
      if (day[index].startTime < day[index - 1].endTime) {
        return `${WEEKDAY_NAMES[weekday - 1]}: two sessions overlap.`
      }
    }
  }
  return null
}

/**
 * Each doctor's weekly working hours, which decide the times that can be
 * booked. The clinic owner can edit any doctor; other doctors their own;
 * receptionists can only view.
 */
export function WorkingHoursPage() {
  const { user } = useAuth()
  const doctors = useDoctors()
  const [doctorId, setDoctorId] = useState('')

  useEffect(() => {
    if (doctorId || !doctors.data || doctors.data.length === 0) return
    const own = doctors.data.find((doctor) => doctor.id === user?.id)
    setDoctorId((own ?? doctors.data[0]).id)
  }, [doctorId, doctors.data, user?.id])

  const canEdit = user?.role === 'DOCTOR' && (user.owner || user.id === doctorId)

  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader
        title="Working hours"
        description="The days and times each doctor sees patients. Appointments can only be booked inside these hours."
      />

      {doctors.isError ? (
        <Card>
          <ErrorState
            title="Doctors could not be loaded"
            message={errorMessage(doctors.error)}
            onRetry={() => void doctors.refetch()}
          />
        </Card>
      ) : (
        <>
          <div className="mb-4 sm:max-w-xs">
            <label htmlFor="hours-doctor" className="mb-1.5 block text-sm font-medium">
              Doctor
            </label>
            <Select id="hours-doctor" value={doctorId} onChange={(event) => setDoctorId(event.target.value)}>
              {doctors.data?.map((doctor) => (
                <option key={doctor.id} value={doctor.id}>
                  {doctor.fullName}
                </option>
              ))}
            </Select>
          </div>
          {doctorId && <ScheduleEditor key={doctorId} doctorId={doctorId} canEdit={canEdit} />}
        </>
      )}
    </div>
  )
}

function ScheduleEditor({ doctorId, canEdit }: { doctorId: string; canEdit: boolean }) {
  const schedule = useSchedule(doctorId)
  const save = useReplaceSchedule(doctorId)
  const [rows, setRows] = useState<SessionRow[] | null>(null)
  const [problem, setProblem] = useState<string | null>(null)
  const [saved, setSaved] = useState(false)

  // Start editing from the saved schedule once it has loaded.
  useEffect(() => {
    if (schedule.data && rows === null) setRows(toRows(schedule.data))
  }, [schedule.data, rows])

  if (schedule.isError) {
    return (
      <Card>
        <ErrorState
          title="Working hours could not be loaded"
          message={errorMessage(schedule.error)}
          onRetry={() => void schedule.refetch()}
        />
      </Card>
    )
  }
  if (rows === null) {
    return (
      <div role="status" aria-label="Loading working hours" className="space-y-3">
        <Skeleton className="h-16" />
        <Skeleton className="h-16" />
        <Skeleton className="h-16" />
      </div>
    )
  }

  function change(key: number, patch: Partial<SessionRow>) {
    setSaved(false)
    setRows((current) => (current ?? []).map((row) => (row.key === key ? { ...row, ...patch } : row)))
  }

  function add(weekday: number) {
    setSaved(false)
    setRows((current) => {
      const existing = (current ?? []).filter((row) => row.weekday === weekday)
      // A second session of the day defaults to the evening.
      const template =
        existing.length === 0
          ? { startTime: '09:00', endTime: '13:00', slotMinutes: 15 }
          : { startTime: '17:00', endTime: '20:00', slotMinutes: existing[0].slotMinutes }
      return [...(current ?? []), { key: nextKey++, weekday, ...template }]
    })
  }

  function remove(key: number) {
    setSaved(false)
    setRows((current) => (current ?? []).filter((row) => row.key !== key))
  }

  function handleSave() {
    const current = rows ?? []
    const invalid = validateSessions(current)
    setProblem(invalid)
    if (invalid) return
    save.mutate(
      current.map(({ weekday, startTime, endTime, slotMinutes }) => ({ weekday, startTime, endTime, slotMinutes })),
      {
        onSuccess: (result) => {
          setRows(toRows(result))
          setSaved(true)
        },
      },
    )
  }

  return (
    <div className="space-y-4">
      {!canEdit && (
        <Alert tone="warning" title="View only">
          Working hours can be changed by the clinic owner, or by the doctor for their own hours.
        </Alert>
      )}
      {problem && <Alert title={problem} />}
      {save.isError && (
        <Alert title="Working hours could not be saved">
          {save.error instanceof ApiError && save.error.fieldErrors.length > 0
            ? save.error.fieldErrors.map((fieldError) => fieldError.message).join(' ')
            : errorMessage(save.error)}
        </Alert>
      )}

      <Card className="divide-y divide-border">
        {WEEKDAY_NAMES.map((name, index) => {
          const weekday = index + 1
          const sessions = rows.filter((row) => row.weekday === weekday)
          return (
            <section key={name} aria-label={name} className="px-4 py-3 sm:px-6">
              <div className="flex items-center justify-between gap-3">
                <h2 className="text-sm font-semibold">{name}</h2>
                {canEdit && (
                  <Button variant="ghost" size="sm" onClick={() => add(weekday)} aria-label={`Add session on ${name}`}>
                    <Plus aria-hidden="true" />
                    Add session
                  </Button>
                )}
              </div>
              {sessions.length === 0 ? (
                <p className="mt-1 text-sm text-muted-foreground">Closed</p>
              ) : (
                <ul className="mt-2 space-y-2">
                  {sessions.map((row) => (
                    <li key={row.key} className="flex flex-wrap items-end gap-2">
                      <label className="text-xs text-muted-foreground">
                        From
                        <Input
                          type="time"
                          className="mt-0.5 w-32"
                          disabled={!canEdit}
                          value={row.startTime}
                          onChange={(event) => change(row.key, { startTime: event.target.value })}
                        />
                      </label>
                      <label className="text-xs text-muted-foreground">
                        To
                        <Input
                          type="time"
                          className="mt-0.5 w-32"
                          disabled={!canEdit}
                          value={row.endTime}
                          onChange={(event) => change(row.key, { endTime: event.target.value })}
                        />
                      </label>
                      <label className="text-xs text-muted-foreground">
                        Each appointment
                        <Select
                          className="mt-0.5 w-32"
                          disabled={!canEdit}
                          value={row.slotMinutes}
                          onChange={(event) => change(row.key, { slotMinutes: Number(event.target.value) })}
                        >
                          {[...new Set([...SLOT_LENGTHS, row.slotMinutes])]
                            .sort((a, b) => a - b)
                            .map((minutes) => (
                              <option key={minutes} value={minutes}>
                                {minutes} min
                              </option>
                            ))}
                        </Select>
                      </label>
                      {canEdit && (
                        <Button
                          variant="ghost"
                          size="icon"
                          aria-label={`Remove ${name} session starting ${row.startTime}`}
                          onClick={() => remove(row.key)}
                        >
                          <Trash2 aria-hidden="true" />
                        </Button>
                      )}
                    </li>
                  ))}
                </ul>
              )}
            </section>
          )
        })}
      </Card>

      {canEdit && (
        <div className="flex items-center justify-end gap-3">
          {saved && (
            <p role="status" className="text-sm text-success">
              Saved
            </p>
          )}
          <Button onClick={handleSave} disabled={save.isPending}>
            {save.isPending && <Loader2 className="animate-spin" aria-hidden="true" />}
            {save.isPending ? 'Saving…' : 'Save working hours'}
          </Button>
        </div>
      )}
    </div>
  )
}
