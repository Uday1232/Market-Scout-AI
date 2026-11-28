'use client';

import React, { useState, useEffect } from 'react';
import { Play } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { apiFetch, ApiError } from '@/lib/api/client';
import { JobStatusResponse } from '@/lib/types';
import { useQueryClient } from '@tanstack/react-query';

interface ScanButtonProps {
  urlId: string;
  disabled?: boolean;
}

export function ScanButton({ urlId, disabled }: ScanButtonProps) {
  const queryClient = useQueryClient();
  const [isScanning, setIsScanning] = useState(false);
  const [jobStatus, setJobStatus] = useState<string | null>(null);
  const [cooldownSeconds, setCooldownSeconds] = useState(0);

  useEffect(() => {
    if (cooldownSeconds <= 0) return;
    const timer = setInterval(() => {
      setCooldownSeconds((prev) => (prev > 0 ? prev - 1 : 0));
    }, 1000);
    return () => clearInterval(timer);
  }, [cooldownSeconds]);

  async function handleScan() {
    setIsScanning(true);
    setJobStatus('QUEUED');

    try {
      const job = await apiFetch<JobStatusResponse>(`/urls/${urlId}/scan`, {
        method: 'POST',
      });

      const targetJobId = job.jobId || job.id;
      if (targetJobId) {
        pollJob(targetJobId);
      } else {
        setIsScanning(false);
        setJobStatus(null);
      }
    } catch (err: unknown) {
      setIsScanning(false);
      setJobStatus(null);
      if (err instanceof ApiError && err.status === 429) {
        setCooldownSeconds(60);
      }
    }
  }

  function pollJob(jobId: string) {
    const pollInterval = setInterval(async () => {
      try {
        const job = await apiFetch<JobStatusResponse>(`/jobs/${jobId}`);
        setJobStatus(job.status);

        if (job.status === 'DONE' || job.status === 'FAILED') {
          clearInterval(pollInterval);
          setIsScanning(false);
          setJobStatus(null);
          queryClient.invalidateQueries({ queryKey: ['competitors'] });
          queryClient.invalidateQueries({ queryKey: ['dashboard'] });
          queryClient.invalidateQueries({ queryKey: ['changes'] });
        }
      } catch {
        clearInterval(pollInterval);
        setIsScanning(false);
        setJobStatus(null);
      }
    }, 2000);
  }

  if (cooldownSeconds > 0) {
    return (
      <Button variant="outline" size="sm" disabled className="text-xs text-slate-400 bg-slate-50">
        Cooldown ({cooldownSeconds}s)
      </Button>
    );
  }

  return (
    <Button
      variant="outline"
      size="sm"
      onClick={handleScan}
      disabled={disabled || isScanning}
      isLoading={isScanning}
      className="text-xs"
    >
      {!isScanning && <Play className="w-3 h-3 text-teal-600 fill-teal-600" />}
      {isScanning ? `${jobStatus || 'Scanning'}...` : 'Scan now'}
    </Button>
  );
}
