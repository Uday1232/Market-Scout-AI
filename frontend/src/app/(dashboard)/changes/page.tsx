'use client';

import React, { useState, useEffect } from 'react';
import { GitCompare, CheckCheck, Eye } from 'lucide-react';
import { useChanges, useChangeDetail } from '@/lib/hooks/useChanges';
import { useAuth } from '@/lib/hooks/useAuth';
import { Header } from '@/components/layout/Header';
import { Badge, SeverityBadge } from '@/components/ui/Badge';
import { Spinner } from '@/components/ui/Spinner';
import { ErrorBanner } from '@/components/ui/ErrorBanner';
import { EmptyState } from '@/components/ui/EmptyState';
import { DiffViewer } from '@/components/changes/DiffViewer';
import { ChangeState, Severity } from '@/lib/types';
import { formatDate, cn } from '@/lib/utils';

export default function ChangesPage() {
  const { canWrite, isDemo } = useAuth();

  const [selectedSeverity, setSelectedSeverity] = useState<Severity | undefined>(undefined);
  const [selectedState, setSelectedState] = useState<ChangeState | undefined>(undefined);
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(null);

  const {
    events,
    isLoading: isFeedLoading,
    error: feedError,
    refetch,
    markRead,
    review,
    isReviewing,
  } = useChanges({
    severity: selectedSeverity,
    state: selectedState,
    unreadOnly,
  });

  const {
    data: detail,
    isLoading: isDetailLoading,
    error: detailError,
  } = useChangeDetail(selectedId);

  // Automatically select the first event when list loads if none selected
  useEffect(() => {
    if (!selectedId && events.length > 0) {
      setSelectedId(events[0].id);
    }
  }, [events, selectedId]);

  async function handleSelectEvent(id: string) {
    setSelectedId(id);
    const event = events.find((e) => e.id === id);
    if (event && !event.read && !isDemo) {
      try {
        await markRead(id);
      } catch {
        // Silently ignore mark-read errors
      }
    }
  }

  async function handleReviewDecision(decision: 'ACCEPT' | 'DISMISS') {
    if (!selectedId) return;
    await review({ id: selectedId, decision });
  }

  return (
    <>
      <Header title="Change Intelligence & Review Feed" />

      <div className="flex-1 flex overflow-hidden p-6 gap-6 max-w-7xl mx-auto w-full">
        {/* Left Column: Filterable Feed */}
        <div className="w-1/3 flex flex-col bg-white rounded-xl border border-slate-200 shadow-xs overflow-hidden shrink-0">
          {/* Filters Bar */}
          <div className="p-4 border-b border-slate-200 bg-slate-50/50 space-y-3">
            {/* Severity Tabs */}
            <div className="flex items-center gap-1 bg-slate-200/60 p-1 rounded-lg text-xs font-medium">
              {(['ALL', 'HIGH', 'MEDIUM', 'LOW'] as const).map((sev) => {
                const isActive = sev === 'ALL' ? !selectedSeverity : selectedSeverity === sev;
                return (
                  <button
                    key={sev}
                    onClick={() => setSelectedSeverity(sev === 'ALL' ? undefined : (sev as Severity))}
                    className={cn(
                      'flex-1 py-1 px-2 rounded-md transition-colors text-center cursor-pointer',
                      isActive ? 'bg-white text-slate-900 shadow-xs font-semibold' : 'text-slate-600 hover:text-slate-900'
                    )}
                  >
                    {sev}
                  </button>
                );
              })}
            </div>

            {/* State & Unread Row */}
            <div className="flex items-center justify-between gap-2 text-xs">
              <select
                value={selectedState || 'ALL'}
                onChange={(e) => setSelectedState(e.target.value === 'ALL' ? undefined : (e.target.value as ChangeState))}
                className="px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg text-slate-700 text-xs focus:ring-2 focus:ring-teal-500"
              >
                <option value="ALL">All States</option>
                <option value="CONFIRMED">Confirmed</option>
                <option value="NEEDS_REVIEW">Needs Review</option>
                <option value="DISMISSED">Dismissed</option>
              </select>

              <label className="flex items-center gap-1.5 text-slate-600 cursor-pointer select-none">
                <input
                  type="checkbox"
                  checked={unreadOnly}
                  onChange={(e) => setUnreadOnly(e.target.checked)}
                  className="rounded text-teal-600 focus:ring-teal-500 w-3.5 h-3.5"
                />
                <span>Unread only</span>
              </label>
            </div>
          </div>

          {/* Event List */}
          <div className="flex-1 overflow-y-auto divide-y divide-slate-100">
            {feedError && (
              <div className="p-4">
                <ErrorBanner onRetry={refetch} message="Failed to load changes." />
              </div>
            )}

            {isFeedLoading && (
              <div className="flex justify-center items-center py-20">
                <Spinner size="md" className="text-teal-600" />
              </div>
            )}

            {!isFeedLoading && events.length === 0 && (
              <div className="p-8 text-center text-xs text-slate-400">
                No change events match the active filters.
              </div>
            )}

            {!isFeedLoading &&
              events.map((event) => {
                const isSelected = event.id === selectedId;

                return (
                  <div
                    key={event.id}
                    onClick={() => handleSelectEvent(event.id)}
                    className={cn(
                      'p-4 transition-colors cursor-pointer text-left',
                      isSelected ? 'bg-teal-50/50 border-l-3 border-teal-600' : 'hover:bg-slate-50',
                      !event.read && 'bg-slate-50/40'
                    )}
                  >
                    <div className="flex items-center justify-between mb-1.5">
                      <span className="text-xs font-bold text-slate-900 truncate mr-2">
                        {event.competitorName}
                      </span>
                      <div className="flex items-center gap-1.5 shrink-0">
                        {!event.read && <span className="w-2 h-2 rounded-full bg-teal-500" title="Unread" />}
                        <SeverityBadge severity={event.severity} />
                      </div>
                    </div>

                    <p className="text-xs text-slate-600 line-clamp-2 mb-2 font-normal">
                      {event.summaryText}
                    </p>

                    <div className="flex items-center justify-between text-[10px] text-slate-400">
                      <span className="font-mono">{formatDate(event.detectedAt)}</span>
                      <Badge variant={event.state === 'CONFIRMED' ? 'success' : event.state === 'NEEDS_REVIEW' ? 'warning' : 'default'}>
                        {event.state}
                      </Badge>
                    </div>
                  </div>
                );
              })}
          </div>
        </div>

        {/* Right Column: Split Diff Panel */}
        <div className="flex-1 overflow-hidden">
          {detailError && <ErrorBanner message="Failed to load change event details." />}

          {isDetailLoading && (
            <div className="flex items-center justify-center h-full bg-white rounded-xl border border-slate-200">
              <Spinner size="lg" className="text-teal-600" />
            </div>
          )}

          {!isDetailLoading && !detail && (
            <EmptyState
              icon={<GitCompare className="w-12 h-12 text-slate-300" />}
              title="No event selected"
              description="Select a change event from the feed to view full before-and-after pricing and plan deltas."
            />
          )}

          {!isDetailLoading && detail && (
            <DiffViewer
              event={detail}
              canReview={canWrite}
              onReview={handleReviewDecision}
              isReviewing={isReviewing}
            />
          )}
        </div>
      </div>
    </>
  );
}
