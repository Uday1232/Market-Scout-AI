import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiFetch } from '../api/client';
import { AlertChannel, Severity } from '../types';

export function useAlertChannels() {
  const queryClient = useQueryClient();

  const { data: channels = [], isLoading, error, refetch } = useQuery<AlertChannel[]>({
    queryKey: ['alert-channels'],
    queryFn: () => apiFetch<AlertChannel[]>('/alert-channels'),
  });

  const addChannelMutation = useMutation({
    mutationFn: (data: {
      type: 'SLACK' | 'DISCORD';
      label: string;
      webhookUrl: string;
      minSeverity: Severity;
    }) =>
      apiFetch<AlertChannel>('/alert-channels', {
        method: 'POST',
        body: JSON.stringify(data),
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['alert-channels'] });
    },
  });

  const updateChannelMutation = useMutation({
    mutationFn: ({
      id,
      ...data
    }: {
      id: string;
      label?: string;
      webhookUrl?: string;
      minSeverity?: Severity;
      enabled?: boolean;
    }) =>
      apiFetch<AlertChannel>(`/alert-channels/${id}`, {
        method: 'PUT',
        body: JSON.stringify(data),
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['alert-channels'] });
    },
  });

  const deleteChannelMutation = useMutation({
    mutationFn: (id: string) =>
      apiFetch<void>(`/alert-channels/${id}`, {
        method: 'DELETE',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['alert-channels'] });
    },
  });

  const testChannelMutation = useMutation({
    mutationFn: (id: string) =>
      apiFetch<{ status: string; statusCode: number }>(`/alert-channels/${id}/test`, {
        method: 'POST',
      }),
  });

  return {
    channels,
    isLoading,
    error,
    refetch,
    addChannel: addChannelMutation.mutateAsync,
    updateChannel: updateChannelMutation.mutateAsync,
    deleteChannel: deleteChannelMutation.mutateAsync,
    testChannel: testChannelMutation.mutateAsync,
    isTesting: testChannelMutation.isPending,
  };
}
