import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'

import {
  confirmRegistrationRequest,
  createRegistrationLink,
  getRegistrationLink,
  listRegistrationRequests,
  rejectRegistrationRequest,
  removeRegistrationLink,
} from '@/services/selfRegistration'

export function useRegistrationLink() {
  return useQuery({ queryKey: ['self-registration', 'link'], queryFn: ({ signal }) => getRegistrationLink(signal) })
}

export function useCreateRegistrationLink() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: () => createRegistrationLink(),
    onSuccess: (link) => queryClient.setQueryData(['self-registration', 'link'], link),
  })
}

export function useRemoveRegistrationLink() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: () => removeRegistrationLink(),
    onSuccess: (link) => queryClient.setQueryData(['self-registration', 'link'], link),
  })
}

/** Requests waiting at the desk. Checked every 20 seconds, since patients submit from their own phones. */
export function useRegistrationRequests() {
  return useQuery({
    queryKey: ['self-registration', 'requests'],
    queryFn: ({ signal }) => listRegistrationRequests(signal),
    refetchInterval: 20_000,
    staleTime: 0,
  })
}

export function useConfirmRegistrationRequest() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: string) => confirmRegistrationRequest(id),
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: ['self-registration', 'requests'] }),
        queryClient.invalidateQueries({ queryKey: ['patients'] }),
        queryClient.invalidateQueries({ queryKey: ['reports'] }),
      ]),
  })
}

export function useRejectRegistrationRequest() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: string) => rejectRegistrationRequest(id),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['self-registration', 'requests'] }),
  })
}
