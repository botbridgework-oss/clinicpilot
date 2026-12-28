import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'

import {
  getProviderStatus,
  listNotifications,
  retryNotification,
  type NotificationListParams,
} from '@/services/notifications'

export function useNotifications(params: NotificationListParams) {
  return useQuery({
    queryKey: ['notifications', 'list', params],
    queryFn: ({ signal }) => listNotifications(params, signal),
    placeholderData: keepPreviousData,
    // Statuses change on their own as messages go out and are delivered.
    refetchInterval: 20_000,
  })
}

export function useProviderStatus() {
  return useQuery({
    queryKey: ['notifications', 'provider'],
    queryFn: ({ signal }) => getProviderStatus(signal),
    staleTime: 5 * 60_000,
  })
}

export function useRetryNotification() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: string) => retryNotification(id),
    // Refresh on failure too: the message may no longer be in a retryable state.
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['notifications', 'list'] }),
  })
}
