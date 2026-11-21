'use client';

import React from 'react';
import { Play, RotateCcw, PlusCircle, CheckCircle2, Loader2, AlertTriangle, ArrowRight } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { useDemoScenario, TrackerStage } from '@/lib/hooks/useDemoScenario';

interface DemoScenarioPanelProps {
  onScenarioComplete?: () => void;
}

const STAGES: { key: TrackerStage; label: string }[] = [
  { key: 'QUEUED', label: 'Queued' },
  { key: 'FETCHED', label: 'Fetched' },
  { key: 'EXTRACTED', label: 'Extracted' },
  { key: 'DETECTED', label: 'Change detected' },
  { key: 'CONFIRMED', label: 'Confirmed' },
];

export function DemoScenarioPanel({ onScenarioComplete }: DemoScenarioPanelProps) {
  const {
    activeStep,
    stage,
    resultSummary,
    rateLimitMessage,
    isTriggering,
    triggerScenario,
    resetTracker,
  } = useDemoScenario(onScenarioComplete);

  const getStageIndex = (s: TrackerStage): number => {
    switch (s) {
      case 'QUEUED': return 0;
      case 'FETCHED': return 1;
      case 'EXTRACTED': return 2;
      case 'DETECTED': return 3;
      case 'CONFIRMED': return 4;
      default: return -1;
    }
  };

  const currentStageIndex = getStageIndex(stage);

  return (
    <div className="bg-gradient-to-r from-slate-900 via-slate-850 to-slate-900 border border-slate-700/80 rounded-2xl p-6 text-white shadow-xl space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
        <div>
          <div className="flex items-center gap-2.5">
            <span className="inline-flex items-center px-2 py-0.5 rounded text-[11px] font-semibold bg-amber-500/20 text-amber-300 border border-amber-500/30 tracking-wide uppercase">
              Interactive Evaluation Sandbox
            </span>
            <span className="text-xs text-slate-400">Live Mock Competitor Target</span>
          </div>
          <h2 className="text-lg font-bold text-white mt-1">
            Simulate SaaS Pricing &amp; Plan Shifts
          </h2>
          <p className="text-xs text-slate-300 max-w-2xl mt-0.5">
            Trigger deterministic pricing shifts or feature additions on the live mock competitor page. MarketScout AI fetches the page through SafeHttpClient, extracts structure via LLM consensus, and deterministically computes exact deltas.
          </p>
        </div>

        {/* Action Controls */}
        <div className="flex flex-wrap items-center gap-2.5 shrink-0">
          <Button
            size="sm"
            variant="primary"
            disabled={isTriggering || stage === 'QUEUED' || stage === 'FETCHED' || stage === 'EXTRACTED'}
            onClick={() => triggerScenario('price-drop')}
            className="bg-teal-500 hover:bg-teal-600 text-white font-medium"
          >
            <Play className="w-3.5 h-3.5 mr-1.5 fill-current" />
            Simulate price drop
          </Button>

          <Button
            size="sm"
            variant="outline"
            disabled={isTriggering || stage === 'QUEUED' || stage === 'FETCHED' || stage === 'EXTRACTED'}
            onClick={() => triggerScenario('add-feature')}
            className="border-slate-600 text-slate-200 hover:bg-slate-800 hover:text-white"
          >
            <PlusCircle className="w-3.5 h-3.5 mr-1.5" />
            Add a feature
          </Button>

          <Button
            size="sm"
            variant="ghost"
            disabled={isTriggering || stage === 'QUEUED' || stage === 'FETCHED' || stage === 'EXTRACTED'}
            onClick={() => triggerScenario('reset')}
            className="text-slate-300 hover:bg-slate-800 hover:text-white"
          >
            <RotateCcw className="w-3.5 h-3.5 mr-1.5" />
            Reset
          </Button>
        </div>
      </div>

      {/* Friendly 429 Rate Limit or Budget Banner */}
      {rateLimitMessage && (
        <div
          role="alert"
          className="bg-amber-950/70 border border-amber-600/60 rounded-xl p-4 flex items-start gap-3 text-amber-200 text-xs shadow-inner"
        >
          <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0 mt-0.5" />
          <div className="space-y-1">
            <p className="font-semibold text-amber-300">Rate Limit or Budget Reached</p>
            <p>{rateLimitMessage}</p>
          </div>
        </div>
      )}

      {/* Live Pipeline Step Tracker */}
      {stage !== 'IDLE' && (
        <div className="bg-slate-950/60 border border-slate-800 rounded-xl p-4 space-y-4">
          <div className="flex items-center justify-between text-xs">
            <span className="font-medium text-slate-300">
              Active Scenario: <strong className="text-teal-400 capitalize">{activeStep}</strong>
            </span>
            {stage === 'CONFIRMED' && (
              <button
                onClick={resetTracker}
                className="text-slate-400 hover:text-slate-200 underline text-[11px]"
              >
                Clear Tracker
              </button>
            )}
          </div>

          <div className="grid grid-cols-2 sm:grid-cols-5 gap-2">
            {STAGES.map((s, idx) => {
              const isPast = currentStageIndex > idx;
              const isCurrent = currentStageIndex === idx;
              const isFuture = currentStageIndex < idx;

              return (
                <div
                  key={s.key}
                  className={`flex items-center gap-2 px-3 py-2 rounded-lg text-xs font-medium transition-all ${
                    isPast
                      ? 'bg-teal-950/60 border border-teal-700/60 text-teal-300'
                      : isCurrent
                        ? 'bg-teal-500/20 border border-teal-500 text-teal-200 shadow-sm shadow-teal-500/20'
                        : 'bg-slate-900 border border-slate-800 text-slate-500'
                  }`}
                >
                  {isPast ? (
                    <CheckCircle2 className="w-3.5 h-3.5 text-teal-400 shrink-0" />
                  ) : isCurrent ? (
                    <Loader2 className="w-3.5 h-3.5 text-teal-400 animate-spin shrink-0" />
                  ) : (
                    <span className="w-3.5 h-3.5 rounded-full border border-slate-700 flex items-center justify-center text-[9px] shrink-0">
                      {idx + 1}
                    </span>
                  )}
                  <span className="truncate">{s.label}</span>
                </div>
              );
            })}
          </div>

          {/* Outcome Result Details */}
          {stage === 'CONFIRMED' && resultSummary && (
            <div className="bg-emerald-950/50 border border-emerald-600/50 rounded-lg p-3 flex items-center justify-between gap-3 text-xs text-emerald-200 animate-fade-in">
              <div className="flex items-center gap-2">
                <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0" />
                <span>
                  <strong>Result:</strong> {resultSummary}
                </span>
              </div>
              <span className="text-[11px] font-mono text-emerald-400 bg-emerald-900/40 px-2 py-0.5 rounded border border-emerald-700/40 shrink-0">
                Confirmed (Instant in Demo)
              </span>
            </div>
          )}

          {stage === 'FAILED' && resultSummary && (
            <div className="bg-red-950/60 border border-red-700/60 rounded-lg p-3 text-xs text-red-200">
              <strong>Execution Error:</strong> {resultSummary}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
