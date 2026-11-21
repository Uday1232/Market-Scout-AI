'use client';

import React from 'react';

export function Header({ title, action }: { title: string; action?: React.ReactNode }) {
  return (
    <header className="h-16 px-8 bg-white border-b border-slate-200 flex items-center justify-between shrink-0 shadow-xs">
      <h1 className="text-lg font-bold text-slate-900 tracking-tight">{title}</h1>
      {action && <div>{action}</div>}
    </header>
  );
}
