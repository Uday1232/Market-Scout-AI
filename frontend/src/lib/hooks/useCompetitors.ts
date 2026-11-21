import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiFetch } from '../api/client';
import { Competitor, JobStatusResponse, MonitoredUrl } from '../types';

export function useCompetitors() {
  const queryClient = useQueryClient();

  const { data: competitors = [], isLoading, error, refetch } = useQuery<Competitor[]>({
    queryKey: ['competitors'],
    queryFn: () => apiFetch<Competitor[]>('/competitors'),
  });

  const addCompetitorMutation = useMutation({
    mutationFn: (data: { name: string; domain: string }) =>
      apiFetch<Competitor>('/competitors', {
        method: 'POST',
        body: JSON.stringify(data),
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['competitors'] });
      queryClient.invalidateQueries({ queryKey: ['dashboard'] });
    },
  });

  const deleteCompetitorMutation = useMutation({
    mutationFn: (id: string) =>
      apiFetch<void>(`/competitors/${id}`, {
        method: 'DELETE',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['competitors'] });
      queryClient.invalidateQueries({ queryKey: ['dashboard'] });
    },
  });

  const addUrlMutation = useMutation({
    mutationFn: ({
      competitorId,
      url,
      pageType = 'PRICING',
      scanFrequency = 'DAILY',
    }: {
      competitorId: string;
      url: string;
      pageType?: string;
      scanFrequency?: string;
    }) =>
      apiFetch<MonitoredUrl>(`/competitors/${competitorId}/urls`, {
        method: 'POST',
        body: JSON.stringify({ url, pageType, scanFrequency }),
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['competitors'] });
      queryClient.invalidateQueries({ queryKey: ['dashboard'] });
    },
  });

  const updateUrlMutation = useMutation({
    mutationFn: ({
      id,
      active,
      scanFrequency,
    }: {
      id: string;
      active?: boolean;
      scanFrequency?: string;
    }) =>
      apiFetch<MonitoredUrl>(`/urls/${id}`, {
        method: 'PATCH',
        body: JSON.stringify({ active, scanFrequency }),
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['competitors'] });
    },
  });

  const deleteUrlMutation = useMutation({
    mutationFn: (id: string) =>
      apiFetch<void>(`/urls/${id}`, {
        method: 'DELETE',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['competitors'] });
      queryClient.invalidateQueries({ queryKey: ['dashboard'] });
    },
  });

  const scanUrlMutation = useMutation({
    mutationFn: (id: string) =>
      apiFetch<JobStatusResponse>(`/urls/${id}/scan`, {
        method: 'POST',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['competitors'] });
    },
  });

  return {
    competitors,
    isLoading,
    error,
    refetch,
    addCompetitor: addCompetitorMutation.mutateAsync,
    deleteCompetitor: deleteCompetitorMutation.mutateAsync,
    addUrl: addUrlMutation.mutateAsync,
    updateUrl: updateUrlMutation.mutateAsync,
    deleteUrl: deleteUrlMutation.mutateAsync,
    scanUrl: scanUrlMutation.mutateAsync,
  };
}
