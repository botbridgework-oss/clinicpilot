import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'

import {
  bookAppointment,
  changeAppointmentStatus,
  getSchedule,
  getSlots,
  listAppointments,
  listDoctors,
  replaceSchedule,
  type AppointmentAction,
  type AppointmentListParams,
  type BookAppointmentInput,
  type ScheduleSession,
  type StatusChangeDetails,
} from '@/services/appointments'

export function useAppointments(params: AppointmentListParams, options: { refetchIntervalMs?: number } = {}) {
  return useQuery({
    queryKey: ['appointments', 'list', params],
    queryFn: ({ signal }) => listAppointments(params, signal),
    placeholderData: keepPreviousData,
    // The queue is shared between the front desk and the doctor's room, so it
    // refreshes by itself while the screen is open.
    refetchInterval: options.refetchIntervalMs,
  })
}

export function useDoctors() {
  return useQuery({
    queryKey: ['doctors'],
    queryFn: ({ signal }) => listDoctors(signal),
    staleTime: 5 * 60_000,
  })
}

export function useSlots(doctorId: string | undefined, date: string | undefined) {
  return useQuery({
    queryKey: ['appointments', 'slots', doctorId, date],
    queryFn: ({ signal }) => getSlots(doctorId as string, date as string, signal),
    enabled: Boolean(doctorId && date),
    // Someone else may book a slot at any moment; never show an old answer.
    staleTime: 0,
  })
}

export function useBookAppointment() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: BookAppointmentInput) => bookAppointment(input),
    // Refresh on failure too: a "slot taken" answer means the slots on screen are out of date.
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['appointments'] }),
  })
}

export function useAppointmentAction() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (variables: { id: string; action: AppointmentAction; details?: StatusChangeDetails }) =>
      changeAppointmentStatus(variables.id, variables.action, variables.details),
    // Refresh on failure too: a conflict means someone else changed it first.
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['appointments'] }),
  })
}

export function useSchedule(doctorId: string | undefined) {
  return useQuery({
    queryKey: ['doctors', doctorId, 'schedule'],
    queryFn: ({ signal }) => getSchedule(doctorId as string, signal),
    enabled: Boolean(doctorId),
  })
}

export function useReplaceSchedule(doctorId: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (sessions: ScheduleSession[]) => replaceSchedule(doctorId, sessions),
    onSuccess: (saved) => {
      queryClient.setQueryData(['doctors', doctorId, 'schedule'], saved)
      return queryClient.invalidateQueries({ queryKey: ['appointments', 'slots'] })
    },
  })
}
