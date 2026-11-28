import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useRouter } from 'next/navigation';
import { apiFetch } from '../api/client';
import { User } from '../types';

export function useAuth() {
  const queryClient = useQueryClient();
  const router = useRouter();

  const { data: user, isLoading, error } = useQuery<User>({
    queryKey: ['auth', 'me'],
    queryFn: () => apiFetch<User>('/auth/me'),
    retry: false,
  });

  const loginMutation = useMutation({
    mutationFn: (credentials: { email: string; password: string }) =>
      apiFetch<User>('/auth/login', {
        method: 'POST',
        body: JSON.stringify(credentials),
      }),
    onSuccess: (data) => {
      queryClient.setQueryData(['auth', 'me'], data);
      router.push('/watchlist');
    },
  });

  const demoMutation = useMutation({
    mutationFn: () =>
      apiFetch<User>('/auth/demo', {
        method: 'POST',
        body: JSON.stringify({}),
      }),
    onSuccess: (data) => {
      queryClient.setQueryData(['auth', 'me'], data);
      router.push('/watchlist');
    },
  });

  const logoutMutation = useMutation({
    mutationFn: () =>
      apiFetch<void>('/auth/logout', {
        method: 'POST',
      }),
    onSuccess: () => {
      queryClient.setQueryData(['auth', 'me'], null);
      queryClient.clear();
      router.push('/login');
    },
  });

  const changePasswordMutation = useMutation({
    mutationFn: (passwords: { currentPassword: string; newPassword: string }) =>
      apiFetch<void>('/auth/change-password', {
        method: 'POST',
        body: JSON.stringify(passwords),
      }),
  });

  const isAdmin = user?.role === 'ADMIN';
  const isDemo = Boolean(user?.demoWorkspace ?? user?.isDemo);
  const canWrite = isAdmin && !isDemo;

  return {
    user,
    isLoading,
    isAuthenticated: Boolean(user),
    isAdmin,
    isDemo,
    canWrite,
    error,
    login: loginMutation.mutateAsync,
    isLoggingIn: loginMutation.isPending,
    demoLogin: demoMutation.mutateAsync,
    isDemoLoggingIn: demoMutation.isPending,
    logout: logoutMutation.mutateAsync,
    changePassword: changePasswordMutation.mutateAsync,
  };
}
