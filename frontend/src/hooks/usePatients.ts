import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'

import {
  createPatient,
  getPatient,
  listPatients,
  updatePatient,
  type Patient,
  type PatientInput,
  type PatientListParams,
} from '@/services/patients'

const keys = {
  all: ['patients'] as const,
  list: (params: PatientListParams) => ['patients', 'list', params] as const,
  detail: (id: string) => ['patients', 'detail', id] as const,
}

export function usePatientList(params: PatientListParams) {
  return useQuery({
    queryKey: keys.list(params),
    queryFn: ({ signal }) => listPatients(params, signal),
    // Keep the current rows on screen while the next page or search loads.
    placeholderData: keepPreviousData,
  })
}

export function usePatient(id: string | undefined) {
  return useQuery({
    queryKey: keys.detail(id ?? ''),
    queryFn: ({ signal }) => getPatient(id as string, signal),
    enabled: Boolean(id),
  })
}

export function useCreatePatient() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: PatientInput) => createPatient(input),
    onSuccess: (patient: Patient) => {
      queryClient.setQueryData(keys.detail(patient.id), patient)
      return queryClient.invalidateQueries({ queryKey: ['patients', 'list'] })
    },
  })
}

export function useUpdatePatient(id: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: PatientInput) => updatePatient(id, input),
    onSuccess: (patient: Patient) => {
      queryClient.setQueryData(keys.detail(patient.id), patient)
      return queryClient.invalidateQueries({ queryKey: ['patients', 'list'] })
    },
  })
}
