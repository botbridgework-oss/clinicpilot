import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query'

import { listMedicineNames } from '@/services/medicines'
import {
  createPrescription,
  discardPrescription,
  getPrescription,
  getVisitPrescription,
  listPrescriptionHistory,
  savePrescription,
  signPrescription,
  type Prescription,
  type PrescriptionContent,
} from '@/services/prescriptions'

export function useVisitPrescription(appointmentId: string | undefined) {
  return useQuery({
    queryKey: ['prescriptions', 'visit', appointmentId],
    queryFn: ({ signal }) => getVisitPrescription(appointmentId as string, signal),
    enabled: Boolean(appointmentId),
    staleTime: 0,
  })
}

export function usePrescription(id: string | undefined) {
  return useQuery({
    queryKey: ['prescriptions', 'detail', id],
    queryFn: ({ signal }) => getPrescription(id as string, signal),
    enabled: Boolean(id),
    staleTime: 0,
  })
}

export function usePrescriptionHistory(patientId: string | undefined) {
  return useQuery({
    queryKey: ['prescriptions', 'history', patientId],
    queryFn: ({ signal }) => listPrescriptionHistory(patientId as string, signal),
    enabled: Boolean(patientId),
  })
}

/** The clinic's medicine names, kept for the session so reopening the editor needs no request. */
export function useMedicineNames() {
  return useQuery({
    queryKey: ['medicines'],
    queryFn: ({ signal }) => listMedicineNames(signal),
    staleTime: 30 * 60_000,
    gcTime: Infinity,
  })
}

/** Shows the server's latest copy everywhere the prescription appears. */
function remember(queryClient: QueryClient, prescription: Prescription) {
  queryClient.setQueryData(['prescriptions', 'detail', prescription.id], prescription)
  return Promise.all([
    queryClient.invalidateQueries({ queryKey: ['prescriptions', 'visit'] }),
    queryClient.invalidateQueries({ queryKey: ['prescriptions', 'history'] }),
  ])
}

/**
 * Starting a prescription starts the consultation and signing one completes
 * the visit, on the server. Refresh everything that shows a visit's status.
 */
function visitChanged(queryClient: QueryClient) {
  return Promise.all([
    queryClient.invalidateQueries({ queryKey: ['appointments'] }),
    queryClient.invalidateQueries({ queryKey: ['reports'] }),
  ])
}

export function useCreatePrescription() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (appointmentId: string) => createPrescription(appointmentId),
    onSuccess: (prescription) => Promise.all([remember(queryClient, prescription), visitChanged(queryClient)]),
  })
}

export function useSavePrescription(id: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (content: PrescriptionContent) => savePrescription(id, content),
    onSuccess: (prescription) => remember(queryClient, prescription),
  })
}

export function useSignPrescription(id: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (version: number) => signPrescription(id, version),
    onSuccess: (prescription) => {
      // Names in the signed prescription are suggested from now on.
      void queryClient.invalidateQueries({ queryKey: ['medicines'] })
      return Promise.all([remember(queryClient, prescription), visitChanged(queryClient)])
    },
  })
}

export function useDiscardPrescription(id: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: () => discardPrescription(id),
    onSuccess: () => {
      queryClient.removeQueries({ queryKey: ['prescriptions', 'detail', id] })
      return Promise.all([
        queryClient.invalidateQueries({ queryKey: ['prescriptions', 'visit'] }),
        queryClient.invalidateQueries({ queryKey: ['prescriptions', 'history'] }),
      ])
    },
  })
}
