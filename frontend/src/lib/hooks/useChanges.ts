import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiFetch } from '../api/client';
import { ChangeEventDetail, ChangeFeedResponse, ChangeState, Severity } from '../types';

export interface ChangeFilters {
  severity?: Severity;
  state?: ChangeState;
  unreadOnly?: boolean;
}

export function useChanges(filters: ChangeFilters = {}) {
  const queryClient = useQueryClient();

  const queryParams = new URLSearchParams();
  if (filters.severity) queryParams.set('severity', filters.severity);
  if (filters.state) queryParams.set('state', filters.state);
  if (filters.unreadOnly) queryParams.set('unreadOnly', 'true');
  queryParams.set('limit', '50');

  const feedQuery = useQuery<ChangeFeedResponse>({
    queryKey: ['changes', 'feed', filters],
    queryFn: () => apiFetch<ChangeFeedResponse>(`/change-events?${queryParams.toString()}`),
  });

  const markReadMutation = useMutation({
    mutationFn: (id: string) =>
      apiFetch<void>(`/change-events/${id}/read`, {
        method: 'PATCH',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['changes'] });
      queryClient.invalidateQueries({ queryKey: ['dashboard', 'summary'] });
    },
  });

  const reviewMutation = useMutation({
    mutationFn: ({ id, decision }: { id: string; decision: 'ACCEPT' | 'DISMISS' }) =>
      apiFetch<void>(`/change-events/${id}/review`, {
        method: 'POST',
        body: JSON.stringify({ decision }),
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['changes'] });
      queryClient.invalidateQueries({ queryKey: ['competitors'] });
      queryClient.invalidateQueries({ queryKey: ['dashboard'] });
    },
  });

  return {
    events: feedQuery.data?.items || [],
    hasMore: feedQuery.data?.hasMore ?? false,
    nextCursor: feedQuery.data?.nextCursor,
    isLoading: feedQuery.isLoading,
    error: feedQuery.error,
    refetch: feedQuery.refetch,
    markRead: markReadMutation.mutateAsync,
    review: reviewMutation.mutateAsync,
    isReviewing: reviewMutation.isPending,
  };
}

export function useChangeDetail(id: string | null) {
  return useQuery<ChangeEventDetail>({
    queryKey: ['changes', 'detail', id],
    queryFn: () => apiFetch<ChangeEventDetail>(`/change-events/${id}`),
    enabled: Boolean(id),
  });
}
