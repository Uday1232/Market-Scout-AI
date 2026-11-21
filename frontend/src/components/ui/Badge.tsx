import React from 'react';
import { cn } from '@/lib/utils';
import { Severity } from '@/lib/types';

export function Badge({
  variant = 'default',
  className,
  children,
}: {
  variant?: 'default' | 'success' | 'warning' | 'danger' | 'info' | 'purple';
  className?: string;
  children: React.ReactNode;
}) {
  const variants = {
    default: 'bg-slate-100 text-slate-700 border-slate-200',
    success: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    warning: 'bg-amber-50 text-amber-700 border-amber-200',
    danger: 'bg-red-50 text-red-700 border-red-200',
    info: 'bg-blue-50 text-blue-700 border-blue-200',
    purple: 'bg-purple-50 text-purple-700 border-purple-200',
  };

  return (
    <span
      className={cn(
        'inline-flex items-center px-2 py-0.5 rounded-full text-xs font-medium border',
        variants[variant],
        className
      )}
    >
      {children}
    </span>
  );
}

export function SeverityBadge({ severity }: { severity: Severity | string }) {
  const sev = severity?.toUpperCase();
  if (sev === 'HIGH') return <Badge variant="danger">HIGH</Badge>;
  if (sev === 'MEDIUM') return <Badge variant="warning">MEDIUM</Badge>;
  return <Badge variant="info">LOW</Badge>;
}
