'use client';

import React, { useState } from 'react';
import { Modal } from '@/components/ui/Modal';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { useCompetitors } from '@/lib/hooks/useCompetitors';
import { ApiError } from '@/lib/api/client';
import { getHumanErrorMessage } from '@/lib/api/errors';

interface AddUrlModalProps {
  competitorId: string | null;
  competitorName: string;
  isOpen: boolean;
  onClose: () => void;
}

export function AddUrlModal({ competitorId, competitorName, isOpen, onClose }: AddUrlModalProps) {
  const { addUrl } = useCompetitors();
  const [url, setUrl] = useState('');
  const [scanFrequency, setScanFrequency] = useState('DAILY');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!competitorId) return;
    setError(null);

    const trimmedUrl = url.trim();
    if (!trimmedUrl) {
      setError('Please provide a URL.');
      return;
    }

    const isHttps = trimmedUrl.startsWith('https://');
    const isLocalDev = trimmedUrl.startsWith('http://localhost') || trimmedUrl.startsWith('http://127.0.0.1');

    if (!isHttps && !isLocalDev) {
      setError('Monitored page URLs must use HTTPS (e.g. https://domain.com/pricing), or http://localhost in local development.');
      return;
    }

    setIsSubmitting(true);
    try {
      await addUrl({ competitorId, url: trimmedUrl, scanFrequency });
      setUrl('');
      onClose();
    } catch (err: unknown) {
      if (err instanceof ApiError) {
        setError(getHumanErrorMessage(err.code, err.message));
      } else {
        setError('Failed to add URL.');
      }
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={`Add Pricing Page for ${competitorName}`}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={isSubmitting}>
            Cancel
          </Button>
          <Button onClick={handleSubmit} isLoading={isSubmitting}>
            Add URL
          </Button>
        </>
      }
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        {error && (
          <div role="alert" className="p-3 bg-red-50 border border-red-200 text-red-700 text-xs rounded-lg">
            {error}
          </div>
        )}

        <Input
          label="Pricing Page URL"
          placeholder="https://competitor.com/pricing"
          value={url}
          onChange={(e) => setUrl(e.target.value)}
          helperText="Must match competitor's domain. SSRF validated upon submission."
          required
        />

        <div>
          <label htmlFor="scan-frequency" className="block text-sm font-medium text-slate-700 mb-1">
            Scan Frequency
          </label>
          <select
            id="scan-frequency"
            value={scanFrequency}
            onChange={(e) => setScanFrequency(e.target.value)}
            className="w-full px-3 py-2 text-sm bg-white border border-slate-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-teal-500"
          >
            <option value="HOURLY">Hourly</option>
            <option value="DAILY">Daily (Recommended)</option>
            <option value="WEEKLY">Weekly</option>
          </select>
        </div>
      </form>
    </Modal>
  );
}
