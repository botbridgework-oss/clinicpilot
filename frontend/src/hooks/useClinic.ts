import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'

import {
  getClinic,
  updateClinic,
  updateDoctorCredentials,
  type ClinicInput,
  type DoctorCredentials,
} from '@/services/clinic'

/** The clinic profile, shared by the header, the forms and the settings page. */
export function useClinic() {
  return useQuery({
    queryKey: ['clinic'],
    queryFn: ({ signal }) => getClinic(signal),
    staleTime: 5 * 60_000,
  })
}

export function useUpdateClinic() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: ClinicInput) => updateClinic(input),
    onSuccess: (clinic) => queryClient.setQueryData(['clinic'], clinic),
  })
}

export function useUpdateDoctorCredentials() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (variables: { doctorId: string; credentials: DoctorCredentials }) =>
      updateDoctorCredentials(variables.doctorId, variables.credentials),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['doctors'] }),
  })
}
