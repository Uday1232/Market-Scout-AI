'use client';

import React from 'react';
import { AlertTriangle } from 'lucide-react';
import { useAuth } from '@/lib/hooks/useAuth';

export function DemoBanner() {
  const { isDemo } = useAuth();

  if (!isDemo) return null;

  return (
    <div
      role="status"
      className="bg-amber-500 text-slate-950 px-4 py-2 text-xs font-semibold flex items-center justify-center gap-2 shadow-inner"
    >
      <AlertTriangle className="w-4 h-4 shrink-0 text-slate-950" />
      <span>
        DEMO WORKSPACE: You are viewing sample competitor pricing data. All write operations (add, scan, review, edit) are disabled.
      </span>
    </div>
  );
}
