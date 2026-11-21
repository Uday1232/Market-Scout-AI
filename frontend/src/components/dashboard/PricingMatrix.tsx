'use client';

import React from 'react';
import { CompetitorPricingMatrix } from '@/lib/types';
import { Card, CardHeader, CardContent } from '@/components/ui/Card';
import { formatCurrency } from '@/lib/utils';
import { SeverityBadge } from '@/components/ui/Badge';

export function PricingMatrix({ matrix, isLoading }: { matrix: CompetitorPricingMatrix[]; isLoading?: boolean }) {
  if (isLoading) {
    return (
      <Card>
        <CardHeader title="Competitive Pricing Matrix" description="Current baseline price points per competitor and tier." />
        <CardContent>
          <div className="py-12 text-center text-xs text-slate-400">Loading pricing matrix...</div>
        </CardContent>
      </Card>
    );
  }

  if (matrix.length === 0) {
    return (
      <Card>
        <CardHeader title="Competitive Pricing Matrix" description="Current baseline price points per competitor and tier." />
        <CardContent>
          <div className="py-12 text-center text-xs text-slate-400">
            No pricing baselines available yet. Add competitors and run initial crawls to generate matrix.
          </div>
        </CardContent>
      </Card>
    );
  }

  return (
    <Card>
      <CardHeader
        title="Competitive Pricing Matrix"
        description="Side-by-side view of active baseline tiers across competitors (native currencies, no FX conversion)."
      />
      <CardContent className="p-0">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs border-collapse">
            <thead>
              <tr className="bg-slate-50/80 border-b border-slate-200 text-slate-500 font-medium">
                <th className="py-3 px-6">Competitor</th>
                <th className="py-3 px-4">Tier / Plan</th>
                <th className="py-3 px-4">Price</th>
                <th className="py-3 px-4">Billing</th>
                <th className="py-3 px-6">Included Features</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {matrix.map((comp) => {
                if (comp.tiers.length === 0) {
                  return (
                    <tr key={comp.competitorId} className="hover:bg-slate-50/50">
                      <td className="py-3.5 px-6 font-bold text-slate-900">{comp.competitorName}</td>
                      <td colSpan={4} className="py-3.5 px-4 text-slate-400 italic">
                        No tiers extracted yet.
                      </td>
                    </tr>
                  );
                }

                return comp.tiers.map((tier, idx) => (
                  <tr key={`${comp.competitorId}-${tier.tierName}`} className="hover:bg-slate-50/50 transition-colors">
                    {idx === 0 ? (
                      <td
                        rowSpan={comp.tiers.length}
                        className="py-3.5 px-6 font-bold text-slate-900 align-top border-r border-slate-100/60"
                      >
                        <span className="block">{comp.competitorName}</span>
                        <span className="text-[10px] text-slate-400 font-normal">{comp.domain}</span>
                      </td>
                    ) : null}

                    <td className="py-3.5 px-4 font-semibold text-slate-800">
                      <div className="flex items-center gap-1.5">
                        <span>{tier.tierName}</span>
                        {tier.hasUnconfirmedChange && tier.changeSeverity && (
                          <SeverityBadge severity={tier.changeSeverity} />
                        )}
                      </div>
                    </td>

                    <td className="py-3.5 px-4 font-bold text-slate-900">
                      {formatCurrency(tier.priceAmount, tier.currency)}
                    </td>

                    <td className="py-3.5 px-4 text-slate-500 uppercase text-[10px] font-mono">
                      {tier.billingPeriod || 'N/A'}
                    </td>

                    <td className="py-3.5 px-6 text-slate-600 max-w-md">
                      {tier.features && tier.features.length > 0 ? (
                        <div className="flex flex-wrap gap-1">
                          {tier.features.slice(0, 4).map((f, fIdx) => (
                            <span
                              key={fIdx}
                              className="inline-block bg-slate-100 px-2 py-0.5 rounded text-[10px] text-slate-700"
                            >
                              {f}
                            </span>
                          ))}
                          {tier.features.length > 4 && (
                            <span className="text-[10px] text-slate-400 self-center">
                              +{tier.features.length - 4} more
                            </span>
                          )}
                        </div>
                      ) : (
                        <span className="text-slate-400 italic">None listed</span>
                      )}
                    </td>
                  </tr>
                ));
              })}
            </tbody>
          </table>
        </div>
      </CardContent>
    </Card>
  );
}
