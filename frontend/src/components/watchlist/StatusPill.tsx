import React from 'react';
import { UrlStatus } from '@/lib/types';
import { cn } from '@/lib/utils';

interface StatusPillProps {
  status: UrlStatus | string;
  className?: string;
}

export function StatusPill({ status, className }: StatusPillProps) {
  const normalized = (status || 'PENDING').toUpperCase();

  const configs: Record<string, { label: string; bg: string; text: string; dot: string }> = {
    SUCCESS: {
      label: 'Success',
      bg: 'bg-emerald-50 border-emerald-200',
      text: 'text-emerald-700',
      dot: 'bg-emerald-500',
    },
    UNCHANGED: {
      label: 'Unchanged',
      bg: 'bg-slate-100 border-slate-200',
      text: 'text-slate-600',
      dot: 'bg-slate-400',
    },
    BLOCKED_BY_WAF: {
      label: 'Blocked by WAF',
      bg: 'bg-red-50 border-red-200',
      text: 'text-red-700',
      dot: 'bg-red-500',
    },
    DISALLOWED_BY_ROBOTS: {
      label: 'Disallowed by Robots',
      bg: 'bg-amber-50 border-amber-200',
      text: 'text-amber-700',
      dot: 'bg-amber-500',
    },
    FETCH_FAILED: {
      label: 'Fetch Failed',
      bg: 'bg-red-50 border-red-200',
      text: 'text-red-700',
      dot: 'bg-red-500',
    },
    EXTRACTION_FAILED: {
      label: 'Extraction Failed',
      bg: 'bg-purple-50 border-purple-200',
      text: 'text-purple-700',
      dot: 'bg-purple-500',
    },
    NEEDS_REVIEW: {
      label: 'Needs Review',
      bg: 'bg-amber-50 border-amber-300',
      text: 'text-amber-800',
      dot: 'bg-amber-500 animate-ping',
    },
    PENDING: {
      label: 'Pending',
      bg: 'bg-slate-50 border-slate-200',
      text: 'text-slate-600',
      dot: 'bg-slate-400',
    },
  };

  const config = configs[normalized] || configs.PENDING;

  return (
    <span
      className={cn(
        'inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-medium border',
        config.bg,
        config.text,
        className
      )}
    >
      <span className={cn('w-1.5 h-1.5 rounded-full', config.dot)} aria-hidden="true" />
      <span>{config.label}</span>
    </span>
  );
}
