'use client';

import React, { useState } from 'react';
import { ExternalLink, CheckCircle, XCircle, AlertTriangle, ArrowRight } from 'lucide-react';
import { ChangeEventDetail } from '@/lib/types';
import { Badge, SeverityBadge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { formatCurrency, formatDelta, isSafeHttpsUrl, formatDate } from '@/lib/utils';
import { Modal } from '@/components/ui/Modal';

interface DiffViewerProps {
  event: ChangeEventDetail;
  canReview?: boolean;
  onReview?: (decision: 'ACCEPT' | 'DISMISS') => Promise<void>;
  isReviewing?: boolean;
}

export function DiffViewer({ event, canReview, onReview, isReviewing }: DiffViewerProps) {
  const [reviewDecision, setReviewDecision] = useState<'ACCEPT' | 'DISMISS' | null>(null);

  const isSafeLink = isSafeHttpsUrl(event.url);
  const isNeedsReview = event.state === 'NEEDS_REVIEW';

  async function handleConfirmReview() {
    if (!reviewDecision || !onReview) return;
    await onReview(reviewDecision);
    setReviewDecision(null);
  }

  return (
    <div className="bg-white rounded-xl border border-slate-200 shadow-xs overflow-hidden flex flex-col h-full">
      {/* Header */}
      <div className="p-6 border-b border-slate-200 bg-slate-50/50 flex flex-col gap-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <SeverityBadge severity={event.severity} />
            <Badge variant={event.state === 'CONFIRMED' ? 'success' : event.state === 'NEEDS_REVIEW' ? 'warning' : 'default'}>
              {event.state}
            </Badge>
          </div>
          <span className="text-xs text-slate-500 font-mono">{formatDate(event.detectedAt)}</span>
        </div>

        <div>
          <h2 className="text-lg font-bold text-slate-900 tracking-tight">{event.competitorName}</h2>
          {isSafeLink ? (
            <a
              href={event.url}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1.5 text-xs text-teal-700 hover:underline mt-0.5"
            >
              <span>{event.url}</span>
              <ExternalLink className="w-3 h-3 text-slate-400" />
            </a>
          ) : (
            <span className="text-xs text-slate-500 font-mono mt-0.5">{event.url}</span>
          )}
        </div>

        {/* Deterministic Java summary text */}
        <p className="text-xs text-slate-700 bg-slate-100/70 p-3 rounded-lg border border-slate-200/60 font-medium">
          {event.summaryText}
        </p>

        {/* Anomalies if present */}
        {event.diff?.anomalies && event.diff.anomalies.length > 0 && (
          <div className="flex flex-col gap-1.5 mt-1">
            {event.diff.anomalies.map((a, i) => (
              <div
                key={i}
                className="flex items-center gap-2 text-xs text-amber-800 bg-amber-50 border border-amber-200 px-3 py-1.5 rounded-lg"
              >
                <AlertTriangle className="w-4 h-4 text-amber-600 shrink-0" />
                <span className="font-semibold uppercase tracking-wider text-[10px]">{a.type}:</span>
                <span>{a.description}</span>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Snapshot Timestamps */}
      <div className="px-6 py-2.5 bg-slate-100/40 border-b border-slate-200 flex items-center justify-between text-[11px] text-slate-500 font-mono">
        <div>Previous baseline: {formatDate(event.previousSnapshotTimestamp)}</div>
        <ArrowRight className="w-3.5 h-3.5 text-slate-400" />
        <div>New snapshot: {formatDate(event.currentSnapshotTimestamp)}</div>
      </div>

      {/* Before vs. After Tier Diffs */}
      <div className="flex-1 p-6 overflow-y-auto space-y-4">
        <h3 className="text-xs font-bold text-slate-900 uppercase tracking-wider text-slate-400">
          Plan & Tier Comparisons
        </h3>

        {(!event.diff?.tierDiffs || event.diff.tierDiffs.length === 0) && (
          <p className="text-xs text-slate-500">No structured tier deltas recorded.</p>
        )}

        {event.diff?.tierDiffs?.map((tier, idx) => {
          const isPriceChange = tier.status === 'CHANGED';
          const isIncrease = tier.isPriceIncrease;

          return (
            <div key={idx} className="p-4 rounded-xl border border-slate-200 bg-white shadow-xs space-y-3">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <span className="text-sm font-bold text-slate-900">{tier.tierName}</span>
                  <Badge variant={tier.status === 'ADDED' ? 'success' : tier.status === 'REMOVED' ? 'danger' : 'info'}>
                    {tier.status}
                  </Badge>
                </div>

                {/* Price Delta Badge */}
                {isPriceChange && tier.priceDeltaPercent !== null && (
                  <span
                    className={`inline-flex items-center px-2 py-0.5 rounded text-xs font-bold ${
                      isIncrease ? 'bg-red-50 text-red-700' : 'bg-emerald-50 text-emerald-700'
                    }`}
                  >
                    {formatDelta(tier.priceDeltaPercent)}
                  </span>
                )}
              </div>

              {/* Price comparison numbers */}
              <div className="grid grid-cols-2 gap-4 p-3 bg-slate-50 rounded-lg text-xs">
                <div>
                  <span className="text-slate-400 block text-[10px] uppercase font-mono">Previous Price</span>
                  <span className="text-slate-700 font-medium">
                    {formatCurrency(tier.oldPrice, tier.currency)}
                    {tier.billingPeriod && ` / ${tier.billingPeriod.toLowerCase()}`}
                  </span>
                </div>
                <div>
                  <span className="text-slate-400 block text-[10px] uppercase font-mono">New Price</span>
                  <span
                    className={`font-bold ${
                      isPriceChange ? (isIncrease ? 'text-red-700' : 'text-emerald-700') : 'text-slate-900'
                    }`}
                  >
                    {formatCurrency(tier.newPrice, tier.currency)}
                    {tier.billingPeriod && ` / ${tier.billingPeriod.toLowerCase()}`}
                  </span>
                </div>
              </div>

              {/* Features Added */}
              {tier.featuresAdded && tier.featuresAdded.length > 0 && (
                <div>
                  <span className="text-[10px] font-bold text-emerald-700 uppercase tracking-wider block mb-1">
                    Features Added
                  </span>
                  <ul className="space-y-1">
                    {tier.featuresAdded.map((feat, fIdx) => (
                      <li key={fIdx} className="text-xs text-emerald-800 flex items-start gap-1.5">
                        <span className="font-bold text-emerald-600">+</span>
                        <span>{feat}</span>
                      </li>
                    ))}
                  </ul>
                </div>
              )}

              {/* Features Removed */}
              {tier.featuresRemoved && tier.featuresRemoved.length > 0 && (
                <div>
                  <span className="text-[10px] font-bold text-red-700 uppercase tracking-wider block mb-1">
                    Features Removed
                  </span>
                  <ul className="space-y-1">
                    {tier.featuresRemoved.map((feat, fIdx) => (
                      <li key={fIdx} className="text-xs text-red-800 flex items-start gap-1.5">
                        <span className="font-bold text-red-600">-</span>
                        <span className="line-through">{feat}</span>
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </div>
          );
        })}
      </div>

      {/* Review Actions for NEEDS_REVIEW */}
      {isNeedsReview && canReview && (
        <div className="p-4 border-t border-slate-200 bg-amber-50/40 flex items-center justify-between">
          <span className="text-xs text-amber-800 font-medium">
            This change triggered an anomaly check and requires manual admin review.
          </span>
          <div className="flex items-center gap-2">
            <Button
              variant="outline"
              size="sm"
              onClick={() => setReviewDecision('DISMISS')}
              disabled={isReviewing}
              className="border-slate-300 text-slate-700 hover:bg-slate-100"
            >
              <XCircle className="w-3.5 h-3.5 mr-1 text-slate-500" /> Dismiss
            </Button>
            <Button
              variant="primary"
              size="sm"
              onClick={() => setReviewDecision('ACCEPT')}
              isLoading={isReviewing}
            >
              <CheckCircle className="w-3.5 h-3.5 mr-1" /> Accept Change
            </Button>
          </div>
        </div>
      )}

      {/* Review Confirmation Modal */}
      <Modal
        isOpen={Boolean(reviewDecision)}
        onClose={() => setReviewDecision(null)}
        title={reviewDecision === 'ACCEPT' ? 'Accept Price Change' : 'Dismiss Change Event'}
        footer={
          <>
            <Button variant="ghost" onClick={() => setReviewDecision(null)} disabled={isReviewing}>
              Cancel
            </Button>
            <Button
              variant={reviewDecision === 'ACCEPT' ? 'primary' : 'danger'}
              onClick={handleConfirmReview}
              isLoading={isReviewing}
            >
              Confirm {reviewDecision === 'ACCEPT' ? 'Accept' : 'Dismiss'}
            </Button>
          </>
        }
      >
        <p className="text-sm text-slate-700">
          {reviewDecision === 'ACCEPT'
            ? 'Accepting this change will advance the baseline snapshot for this URL, update the pricing matrix, and dispatch outbound webhook alerts.'
            : 'Dismissing this change will mark the event as DISMISSED and ignore this snapshot version without updating the baseline.'}
        </p>
      </Modal>
    </div>
  );
}
