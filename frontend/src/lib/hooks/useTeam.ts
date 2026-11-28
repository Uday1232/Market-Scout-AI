import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiFetch } from '../api/client';
import { CreateMemberResponse, Role, TeamMember } from '../types';

export function useTeam(enabled: boolean = true) {
  const queryClient = useQueryClient();

  const { data: members = [], isLoading, error, refetch } = useQuery<TeamMember[]>({
    queryKey: ['team', 'members'],
    queryFn: () => apiFetch<TeamMember[]>('/members'),
    enabled,
  });

  const createMemberMutation = useMutation({
    mutationFn: (data: { email: string; role: Role }) =>
      apiFetch<CreateMemberResponse>('/members', {
        method: 'POST',
        body: JSON.stringify(data),
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['team', 'members'] });
    },
  });

  const deleteMemberMutation = useMutation({
    mutationFn: (id: string) =>
      apiFetch<void>(`/members/${id}`, {
        method: 'DELETE',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['team', 'members'] });
    },
  });

  return {
    members,
    isLoading,
    error,
    refetch,
    createMember: createMemberMutation.mutateAsync,
    deleteMember: deleteMemberMutation.mutateAsync,
  };
}
