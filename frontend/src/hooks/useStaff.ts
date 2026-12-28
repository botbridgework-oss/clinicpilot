import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'

import { createStaff, listStaff, resetStaffPassword, setStaffActive, type NewStaffInput } from '@/services/staff'

export function useStaff() {
  return useQuery({ queryKey: ['staff'], queryFn: ({ signal }) => listStaff(signal) })
}

/** Staff changes also change who appears in the doctor lists. */
function useStaffMutation<V>(mutationFn: (variables: V) => Promise<unknown>) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn,
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: ['staff'] }),
        queryClient.invalidateQueries({ queryKey: ['doctors'] }),
      ]),
  })
}

export function useCreateStaff() {
  return useStaffMutation((input: NewStaffInput) => createStaff(input))
}

export function useSetStaffActive() {
  return useStaffMutation((variables: { id: string; active: boolean }) =>
    setStaffActive(variables.id, variables.active),
  )
}

export function useResetStaffPassword() {
  return useStaffMutation((variables: { id: string; password: string }) =>
    resetStaffPassword(variables.id, variables.password),
  )
}
