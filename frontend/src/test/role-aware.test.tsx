import { describe, it, expect, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import React from 'react';
import { DemoBanner } from '@/components/layout/DemoBanner';
import * as useAuthModule from '@/lib/hooks/useAuth';

describe('Role-Aware & Demo UI Protections', () => {
  it('renders prominent demo workspace banner when user is in a demo workspace', () => {
    vi.spyOn(useAuthModule, 'useAuth').mockReturnValue({
      user: {
        id: 'demo-user',
        email: 'demo@marketscout.ai',
        role: 'VIEWER',
        workspaceId: 'ws-demo',
        demoWorkspace: true,
        createdAt: '2026-11-20T00:00:00Z',
      },
      isLoading: false,
      isAuthenticated: true,
      isAdmin: false,
      isDemo: true,
      canWrite: false,
      error: null,
      login: vi.fn(),
      isLoggingIn: false,
      demoLogin: vi.fn(),
      isDemoLoggingIn: false,
      logout: vi.fn(),
      changePassword: vi.fn(),
    });

    render(<DemoBanner />);

    expect(screen.getByRole('status')).toBeInTheDocument();
    expect(
      screen.getByText(/DEMO WORKSPACE: You are viewing sample competitor pricing data/i)
    ).toBeInTheDocument();
  });

  it('does NOT render demo banner for regular non-demo users', () => {
    vi.spyOn(useAuthModule, 'useAuth').mockReturnValue({
      user: {
        id: 'admin-user',
        email: 'admin@marketscout.ai',
        role: 'ADMIN',
        workspaceId: 'ws-prod',
        demoWorkspace: false,
        createdAt: '2026-11-20T00:00:00Z',
      },
      isLoading: false,
      isAuthenticated: true,
      isAdmin: true,
      isDemo: false,
      canWrite: true,
      error: null,
      login: vi.fn(),
      isLoggingIn: false,
      demoLogin: vi.fn(),
      isDemoLoggingIn: false,
      logout: vi.fn(),
      changePassword: vi.fn(),
    });

    const { container } = render(<DemoBanner />);
    expect(container.firstChild).toBeNull();
  });
});
