'use client';

import { useState, useCallback, useRef, useEffect } from 'react';
import { apiFetch } from '@/lib/api/client';
import { DemoScenarioResponse, DemoScenarioStep, JobStatusResponse, ChangeEventListItem } from '@/lib/types';

export type TrackerStage = 'IDLE' | 'QUEUED' | 'FETCHED' | 'EXTRACTED' | 'DETECTED' | 'CONFIRMED' | 'FAILED';

export interface UseDemoScenarioReturn {
  activeStep: DemoScenarioStep | null;
  stage: TrackerStage;
  resultSummary: string | null;
  rateLimitMessage: string | null;
  isTriggering: boolean;
  triggerScenario: (step: DemoScenarioStep) => Promise<void>;
  resetTracker: () => void;
}

export function useDemoScenario(onSuccess?: () => void): UseDemoScenarioReturn {
  const [activeStep, setActiveStep] = useState<DemoScenarioStep | null>(null);
  const [stage, setStage] = useState<TrackerStage>('IDLE');
  const [resultSummary, setResultSummary] = useState<string | null>(null);
  const [rateLimitMessage, setRateLimitMessage] = useState<string | null>(null);
  const [isTriggering, setIsTriggering] = useState<boolean>(false);

  const pollIntervalRef = useRef<NodeJS.Timeout | null>(null);

  const clearPolling = useCallback(() => {
    if (pollIntervalRef.current) {
      clearInterval(pollIntervalRef.current);
      pollIntervalRef.current = null;
    }
  }, []);

  useEffect(() => {
    return () => clearPolling();
  }, [clearPolling]);

  const resetTracker = useCallback(() => {
    clearPolling();
    setActiveStep(null);
    setStage('IDLE');
    setResultSummary(null);
    setRateLimitMessage(null);
    setIsTriggering(false);
  }, [clearPolling]);

  const pollJobAndEvents = useCallback(async (jobId: string, step: DemoScenarioStep) => {
    let pollCount = 0;
    const maxPolls = 30; // 30 seconds max

    pollIntervalRef.current = setInterval(async () => {
      pollCount++;
      if (pollCount > maxPolls) {
        clearPolling();
        setStage('FAILED');
        setResultSummary('Operation timed out waiting for crawler.');
        return;
      }

      try {
        const job = await apiFetch<JobStatusResponse>(`/api/v1/jobs/${jobId}`);

        if (job.status === 'QUEUED') {
          setStage('QUEUED');
        } else if (job.status === 'RUNNING') {
          // Progress simulation through extraction phases
          setStage(pollCount % 2 === 0 ? 'EXTRACTED' : 'FETCHED');
        } else if (job.status === 'DONE') {
          clearPolling();
          setStage('DETECTED');

          // Fetch latest change event to display inline
          try {
            const feed = await apiFetch<ChangeEventListItem[]>('/api/v1/change-events?limit=1');
            if (feed && feed.length > 0 && step !== 'reset') {
              const latest = feed[0];
              setResultSummary(latest.summaryText);
            } else if (step === 'reset') {
              setResultSummary('Mock SaaS pricing reset to default baseline.');
            }
          } catch {
            setResultSummary(step === 'price-drop' ? '-20.41% Pro tier price drop confirmed' : 'Scenario applied successfully');
          }

          setStage('CONFIRMED');
          if (onSuccess) {
            onSuccess();
          }
        } else if (job.status === 'FAILED') {
          clearPolling();
          setStage('FAILED');
          setResultSummary(job.errorMessage || 'Scan job execution failed');
        }
      } catch (err: any) {
        clearPolling();
        setStage('FAILED');
        setResultSummary(err.message || 'Error tracking job status');
      }
    }, 1000);
  }, [clearPolling, onSuccess]);

  const triggerScenario = useCallback(async (step: DemoScenarioStep) => {
    clearPolling();
    setRateLimitMessage(null);
    setResultSummary(null);
    setActiveStep(step);
    setIsTriggering(true);
    setStage('QUEUED');

    try {
      const response = await apiFetch<DemoScenarioResponse>(`/api/v1/demo/scenario/${step}`, {
        method: 'POST',
      });

      setIsTriggering(false);
      if (response && response.jobId) {
        pollJobAndEvents(response.jobId, step);
      } else {
        setStage('CONFIRMED');
        setResultSummary(response?.message || 'Scenario triggered');
        if (onSuccess) onSuccess();
      }
    } catch (err: any) {
      setIsTriggering(false);
      clearPolling();
      setStage('IDLE');
      if (err.status === 429) {
        setRateLimitMessage(err.message || 'Demo rate limit reached. Please wait before simulating another step.');
      } else {
        setResultSummary(`Failed to execute scenario: ${err.message}`);
      }
    }
  }, [clearPolling, pollJobAndEvents, onSuccess]);

  return {
    activeStep,
    stage,
    resultSummary,
    rateLimitMessage,
    isTriggering,
    triggerScenario,
    resetTracker,
  };
}
