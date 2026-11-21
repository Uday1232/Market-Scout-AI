'use client';

import React from 'react';
import { Sidebar } from '@/components/layout/Sidebar';
import { DemoBanner } from '@/components/layout/DemoBanner';

export default function DashboardLayout({ children }: { children: React.ReactNode }) {
  return (
    <div className="flex flex-col h-screen w-screen overflow-hidden bg-slate-50">
      <DemoBanner />
      <div className="flex flex-1 h-full overflow-hidden">
        <Sidebar />
        <main className="flex-1 flex flex-col h-full overflow-y-auto">
          {children}
        </main>
      </div>
    </div>
  );
}
