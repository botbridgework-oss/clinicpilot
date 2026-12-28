import { keepPreviousData, useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query'

import { addPayment, getBilling, setBill, voidPayment, type Billing } from '@/services/billing'
import { getReport, type PaymentMode, type ReportParams } from '@/services/reports'

export function useReport(params: ReportParams) {
  return useQuery({
    queryKey: ['reports', 'summary', params],
    queryFn: ({ signal }) => getReport(params, signal),
    placeholderData: keepPreviousData,
    // Visits, recalls and messages all feed the report, so read it afresh each time it is opened.
    staleTime: 0,
  })
}

export function useBilling(appointmentId: string) {
  return useQuery({
    queryKey: ['billing', appointmentId],
    queryFn: ({ signal }) => getBilling(appointmentId, signal),
    staleTime: 0,
  })
}

/** After any money change: show the new bill at once, and refresh lists and reports that include it. */
function afterChange(queryClient: QueryClient, appointmentId: string) {
  return {
    onSuccess: (billing: Billing) => queryClient.setQueryData(['billing', appointmentId], billing),
    onSettled: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: ['billing', appointmentId] }),
        queryClient.invalidateQueries({ queryKey: ['appointments'] }),
        queryClient.invalidateQueries({ queryKey: ['reports'] }),
      ]),
  }
}

export function useSetBill(appointmentId: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (amount: number) => setBill(appointmentId, amount),
    ...afterChange(queryClient, appointmentId),
  })
}

export function useAddPayment(appointmentId: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (payment: { amount: number; mode: PaymentMode; referenceNo: string | null }) =>
      addPayment(appointmentId, payment),
    ...afterChange(queryClient, appointmentId),
  })
}

export function useVoidPayment(appointmentId: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (variables: { paymentId: string; reason: string }) =>
      voidPayment(variables.paymentId, variables.reason),
    ...afterChange(queryClient, appointmentId),
  })
}
