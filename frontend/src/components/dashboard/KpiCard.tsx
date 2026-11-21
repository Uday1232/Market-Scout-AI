import React from 'react';
import { cn } from '@/lib/utils';

interface KpiCardProps {
  title: string;
  value: number | string;
  icon: React.ReactNode;
  subtitle?: string;
  badge?: string;
  alert?: boolean;
}

export function KpiCard({ title, value, icon, subtitle, badge, alert }: KpiCardProps) {
  return (
    <div
      className={cn(
        'bg-white border rounded-xl p-5 shadow-xs flex flex-col justify-between transition-all',
        alert ? 'border-amber-300 bg-amber-50/20' : 'border-slate-200'
      )}
    >
      <div className="flex items-center justify-between mb-3">
        <span className="text-xs font-semibold text-slate-500 uppercase tracking-wider">{title}</span>
        <div className={cn('p-2 rounded-lg text-slate-600 bg-slate-50 border border-slate-100', alert && 'text-amber-600 bg-amber-50')}>
          {icon}
        </div>
      </div>

      <div className="flex items-baseline justify-between">
        <div className="text-2xl font-bold text-slate-900 tracking-tight">{value}</div>
        {badge && (
          <span
            className={cn(
              'px-2 py-0.5 rounded-full text-xs font-medium border',
              alert ? 'bg-amber-100 text-amber-800 border-amber-200' : 'bg-slate-100 text-slate-700 border-slate-200'
            )}
          >
            {badge}
          </span>
        )}
      </div>

      {subtitle && <p className="text-xs text-slate-500 mt-2">{subtitle}</p>}
    </div>
  );
}
