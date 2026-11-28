'use client';

import React from 'react';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import {
  Eye,
  GitCompare,
  LayoutDashboard,
  Bell,
  Users,
  LogOut,
  Radar,
} from 'lucide-react';
import { useAuth } from '@/lib/hooks/useAuth';
import { cn } from '@/lib/utils';
import { Badge } from '../ui/Badge';

const NAV_ITEMS = [
  { label: 'Watchlist', href: '/watchlist', icon: Eye },
  { label: 'Changes', href: '/changes', icon: GitCompare },
  { label: 'Dashboard', href: '/dashboard', icon: LayoutDashboard },
  { label: 'Alerts', href: '/alerts', icon: Bell },
  { label: 'Team', href: '/team', icon: Users },
];

export function Sidebar() {
  const pathname = usePathname();
  const { user, logout } = useAuth();

  return (
    <aside className="w-64 bg-slate-900 border-r border-slate-800 flex flex-col shrink-0 text-slate-300">
      {/* Brand Header */}
      <div className="h-16 flex items-center gap-2.5 px-6 border-b border-slate-800">
        <div className="w-8 h-8 rounded-lg bg-teal-500/10 border border-teal-500/20 flex items-center justify-center text-teal-400">
          <Radar className="w-5 h-5 text-teal-400 animate-pulse" />
        </div>
        <div className="flex flex-col">
          <span className="font-bold text-sm tracking-tight text-white">MarketScout AI</span>
          <span className="text-[10px] text-teal-400 font-mono tracking-wider uppercase">Pricing Intel</span>
        </div>
      </div>

      {/* Navigation Links */}
      <nav className="flex-1 px-3 py-4 space-y-1">
        {NAV_ITEMS.map((item) => {
          const Icon = item.icon;
          const isActive = pathname === item.href || pathname.startsWith(`${item.href}/`);

          return (
            <Link
              key={item.href}
              href={item.href}
              className={cn(
                'flex items-center gap-3 px-3.5 py-2.5 rounded-lg text-sm font-medium transition-colors cursor-pointer',
                isActive
                  ? 'bg-teal-500/15 text-teal-300 font-semibold border-l-2 border-teal-400 pl-3'
                  : 'text-slate-400 hover:text-slate-200 hover:bg-slate-800/60'
              )}
            >
              <Icon className={cn('w-4 h-4', isActive ? 'text-teal-400' : 'text-slate-400')} />
              <span>{item.label}</span>
            </Link>
          );
        })}
      </nav>

      {/* User & Logout Section */}
      <div className="p-4 border-t border-slate-800 bg-slate-950/40">
        <div className="flex items-center justify-between mb-3">
          <div className="truncate mr-2">
            <p className="text-xs font-medium text-slate-200 truncate">{user?.email || 'Loading...'}</p>
            <div className="flex items-center gap-1.5 mt-0.5">
              <Badge variant={user?.role === 'ADMIN' ? 'purple' : 'default'} className="text-[10px] py-0 px-1.5">
                {user?.role || 'VIEWER'}
              </Badge>
              {(user?.demoWorkspace || user?.isDemo) && (
                <span className="text-[10px] bg-amber-500/20 text-amber-300 px-1 rounded font-mono">DEMO</span>
              )}
            </div>
          </div>
          <button
            onClick={() => logout()}
            className="p-1.5 text-slate-400 hover:text-red-400 rounded-lg hover:bg-slate-800 transition-colors cursor-pointer"
            title="Log out"
            aria-label="Log out"
          >
            <LogOut className="w-4 h-4" />
          </button>
        </div>
      </div>
    </aside>
  );
}
