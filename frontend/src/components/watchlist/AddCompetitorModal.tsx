'use client';

import React, { useState } from 'react';
import { Modal } from '@/components/ui/Modal';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { useCompetitors } from '@/lib/hooks/useCompetitors';
import { ApiError } from '@/lib/api/client';
import { getHumanErrorMessage } from '@/lib/api/errors';

interface AddCompetitorModalProps {
  isOpen: boolean;
  onClose: () => void;
}

export function AddCompetitorModal({ isOpen, onClose }: AddCompetitorModalProps) {
  const { addCompetitor } = useCompetitors();
  const [name, setName] = useState('');
  const [domain, setDomain] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);

    if (!name.trim() || !domain.trim()) {
      setError('Please provide both competitor name and domain.');
      return;
    }

    setIsSubmitting(true);
    try {
      await addCompetitor({ name: name.trim(), domain: domain.trim() });
      setName('');
      setDomain('');
      onClose();
    } catch (err: unknown) {
      if (err instanceof ApiError) {
        setError(getHumanErrorMessage(err.code, err.message));
      } else {
        setError('Failed to add competitor.');
      }
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title="Add New Competitor"
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={isSubmitting}>
            Cancel
          </Button>
          <Button onClick={handleSubmit} isLoading={isSubmitting}>
            Add Competitor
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
          label="Competitor Name"
          placeholder="Acme Corp"
          value={name}
          onChange={(e) => setName(e.target.value)}
          required
        />

        <Input
          label="Domain"
          placeholder="acme.com"
          value={domain}
          onChange={(e) => setDomain(e.target.value)}
          helperText="Enter domain name without http/https (e.g. competitor.com)"
          required
        />
      </form>
    </Modal>
  );
}
