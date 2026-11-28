'use client';

import React, { useState } from 'react';
import { Globe, Building2, TrendingUp, AlertCircle, RefreshCw } from 'lucide-react';
import { useDashboard } from '@/lib/hooks/useDashboard';
import { useAuth } from '@/lib/hooks/useAuth';
import { Header } from '@/components/layout/Header';
import { KpiCard } from '@/components/dashboard/KpiCard';
import { PricingMatrix } from '@/components/dashboard/PricingMatrix';
import { PriceTrendChart } from '@/components/dashboard/PriceTrendChart';
import { DemoScenarioPanel } from '@/components/dashboard/DemoScenarioPanel';
import { Button } from '@/components/ui/Button';
import { ErrorBanner } from '@/components/ui/ErrorBanner';

export default function DashboardPage() {
  const [activeRank, setActiveRank] = useState<'ENTRY' | 'MID' | 'TOP'>('ENTRY');
  const { user } = useAuth();

  const {
    summary,
    isSummaryLoading,
    summaryError,
    matrix,
    isMatrixLoading,
    matrixError,
    trends,
    isTrendsLoading,
    trendsError,
    refetchAll,
  } = useDashboard(activeRank);

  const hasError = Boolean(summaryError || matrixError || trendsError);

  return (
    <>
      <Header
        title="Executive Intelligence Dashboard"
        action={
          <Button variant="outline" size="sm" onClick={refetchAll}>
            <RefreshCw className="w-3.5 h-3.5 mr-1 text-slate-500" /> Refresh
          </Button>
        }
      />

      <div className="p-8 max-w-7xl mx-auto w-full space-y-8">
        {hasError && <ErrorBanner onRetry={refetchAll} message="Failed to load some dashboard metrics." />}

        {/* Demo Interactive Evaluation Sandbox */}
        {(user?.demoWorkspace || user?.isDemo) && (
          <DemoScenarioPanel onScenarioComplete={refetchAll} />
        )}

        {/* Four Main KPI Cards */}
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-5">
          <KpiCard
            title="Monitored URLs"
            value={isSummaryLoading ? '...' : summary?.monitoredUrls ?? 0}
            icon={<Globe className="w-5 h-5 text-teal-600" />}
            subtitle="Active competitor pricing pages"
          />

          <KpiCard
            title="Competitors"
            value={isSummaryLoading ? '...' : summary?.competitors ?? 0}
            icon={<Building2 className="w-5 h-5 text-blue-600" />}
            subtitle="Tracked vendor domains"
          />

          <KpiCard
            title="Confirmed HIGH Changes"
            value={isSummaryLoading ? '...' : summary?.confirmedHighChanges ?? 0}
            icon={<TrendingUp className="w-5 h-5 text-red-600" />}
            subtitle="Last 30 calendar days"
            badge="Alert-worthy"
          />

          <KpiCard
            title="Items Needing Review"
            value={isSummaryLoading ? '...' : summary?.needsReview ?? 0}
            icon={<AlertCircle className="w-5 h-5 text-amber-600" />}
            subtitle="Anomaly checks awaiting review"
            alert={Boolean(summary?.needsReview && summary.needsReview > 0)}
          />
        </div>

        {/* Secondary KPI Bar: Monthly crawling efficiency */}
        {summary && (
          <div className="bg-white border border-slate-200/80 rounded-xl px-6 py-3 flex items-center justify-between text-xs text-slate-600 shadow-2xs">
            <div className="flex items-center gap-6">
              <span>
                <strong>{summary.crawlsThisMonth}</strong> crawls completed this month
              </span>
              <span className="text-slate-300">•</span>
              <span className="text-emerald-700 font-medium">
                <strong>{summary.unchangedCrawls}</strong> crawls skipped via hash comparison (0 LLM tokens spent)
              </span>
            </div>
            <span className="text-[11px] text-slate-400 font-mono">Autonomous Consensus Engine</span>
          </div>
        )}

        {/* Pricing Matrix */}
        <PricingMatrix matrix={matrix} isLoading={isMatrixLoading} />

        {/* Price History Trends Chart */}
        <PriceTrendChart
          trends={trends}
          activeRank={activeRank}
          onRankChange={setActiveRank}
          isLoading={isTrendsLoading}
        />
      </div>
    </>
  );
}
