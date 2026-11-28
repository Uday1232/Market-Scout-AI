'use client';

import React from 'react';
import {
  ResponsiveContainer,
  LineChart,
  Line,
  XAxis,
  YAxis,
  Tooltip,
  CartesianGrid,
  Legend,
} from 'recharts';
import { PriceTrendsResponse } from '@/lib/types';
import { Card, CardHeader, CardContent } from '@/components/ui/Card';

interface PriceTrendChartProps {
  trends?: PriceTrendsResponse;
  activeRank: 'ENTRY' | 'MID' | 'TOP';
  onRankChange: (rank: 'ENTRY' | 'MID' | 'TOP') => void;
  isLoading?: boolean;
}

const LINE_COLORS = [
  '#0d9488', // Teal
  '#2563eb', // Blue
  '#7c3aed', // Purple
  '#ea580c', // Orange
  '#db2777', // Pink
  '#475569', // Slate
];

export function PriceTrendChart({ trends, activeRank, onRankChange, isLoading }: PriceTrendChartProps) {
  // Transform step series into points suitable for Recharts step-line chart
  const series = trends?.series || [];

  // Collect all unique dates across all competitor series
  const allDatesSet = new Set<string>();
  series.forEach((s) => {
    const pts = s.points || s.dataPoints || [];
    pts.forEach((p) => {
      const d = p.date || (p.timestamp ? new Date(p.timestamp).toLocaleDateString('en-US', { month: 'short', day: 'numeric' }) : '');
      if (d) allDatesSet.add(d);
    });
  });
  const sortedDates = Array.from(allDatesSet).sort();

  // Create unified timeline data points
  const chartData = sortedDates.map((date) => {
    const point: Record<string, string | number> = { date };
    series.forEach((s) => {
      const pts = s.points || s.dataPoints || [];
      const match = pts.find((dp) => {
        const d = dp.date || (dp.timestamp ? new Date(dp.timestamp).toLocaleDateString('en-US', { month: 'short', day: 'numeric' }) : '');
        return d === date;
      });
      if (match) {
        point[s.competitorName] = match.price;
      }
    });
    return point;
  });

  return (
    <Card>
      <CardHeader
        title="Price History Trends (6 Months)"
        description="Step-line comparison showing how competitor pricing plans adjusted over time."
        action={
          <div className="flex items-center gap-1 bg-slate-100 p-1 rounded-lg text-xs font-medium">
            {(['ENTRY', 'MID', 'TOP'] as const).map((r) => (
              <button
                key={r}
                onClick={() => onRankChange(r)}
                className={`py-1 px-3 rounded-md transition-colors cursor-pointer ${
                  activeRank === r ? 'bg-white text-slate-900 shadow-xs font-semibold' : 'text-slate-600 hover:text-slate-900'
                }`}
              >
                {r === 'ENTRY' ? 'Entry Level' : r === 'MID' ? 'Middle Tier' : 'Top Tier'}
              </button>
            ))}
          </div>
        }
      />

      <CardContent>
        <p className="text-[11px] text-slate-500 mb-4 italic">
          * Note: Prices are shown in each competitor&apos;s native published currency. FX currency conversion is intentionally omitted per architecture rule A4.
        </p>

        {isLoading ? (
          <div className="h-72 flex items-center justify-center text-xs text-slate-400">Loading trend chart...</div>
        ) : chartData.length === 0 ? (
          <div className="h-72 flex items-center justify-center text-xs text-slate-400">
            No historical price trends available for this tier rank.
          </div>
        ) : (
          <div className="h-72 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={chartData} margin={{ top: 10, right: 30, left: 0, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" stroke="#f1f5f9" />
                <XAxis dataKey="date" stroke="#94a3b8" fontSize={11} tickLine={false} />
                <YAxis stroke="#94a3b8" fontSize={11} tickLine={false} />
                <Tooltip
                  contentStyle={{
                    backgroundColor: '#ffffff',
                    borderColor: '#cbd5e1',
                    borderRadius: '8px',
                    fontSize: '12px',
                    boxShadow: '0 4px 6px -1px rgb(0 0 0 / 0.1)',
                  }}
                />
                <Legend wrapperStyle={{ fontSize: '12px', paddingTop: '10px' }} />
                {series.map((s, idx) => (
                  <Line
                    key={s.competitorId}
                    type="stepAfter"
                    dataKey={s.competitorName}
                    name={`${s.competitorName} (${s.currency})`}
                    stroke={LINE_COLORS[idx % LINE_COLORS.length]}
                    strokeWidth={2}
                    dot={{ r: 3 }}
                    connectNulls
                  />
                ))}
              </LineChart>
            </ResponsiveContainer>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
