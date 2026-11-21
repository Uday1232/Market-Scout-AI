'use client';

import React, { useState, useEffect } from 'react';
import { Modal } from '@/components/ui/Modal';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { AlertChannel, Severity } from '@/lib/types';
import { useAlertChannels } from '@/lib/hooks/useAlertChannels';
import { ApiError } from '@/lib/api/client';
import { getHumanErrorMessage } from '@/lib/api/errors';

interface ChannelModalProps {
  isOpen: boolean;
  onClose: () => void;
  channelToEdit?: AlertChannel | null;
}

export function ChannelModal({ isOpen, onClose, channelToEdit }: ChannelModalProps) {
  const { addChannel, updateChannel } = useAlertChannels();

  const [type, setType] = useState<'SLACK' | 'DISCORD'>('SLACK');
  const [label, setLabel] = useState('');
  const [webhookUrl, setWebhookUrl] = useState('');
  const [minSeverity, setMinSeverity] = useState<Severity>('HIGH');
  const [enabled, setEnabled] = useState(true);

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (channelToEdit) {
      setType(channelToEdit.type);
      setLabel(channelToEdit.label);
      setWebhookUrl(''); // URL is not pre-populated because it's masked
      setMinSeverity(channelToEdit.minSeverity);
      setEnabled(channelToEdit.enabled);
    } else {
      setType('SLACK');
      setLabel('');
      setWebhookUrl('');
      setMinSeverity('HIGH');
      setEnabled(true);
    }
    setError(null);
  }, [channelToEdit, isOpen]);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);

    if (!label.trim()) {
      setError('Please provide a channel label.');
      return;
    }

    if (!channelToEdit && !webhookUrl.trim()) {
      setError('Please provide a webhook URL.');
      return;
    }

    if (webhookUrl.trim() && !webhookUrl.trim().startsWith('https://')) {
      setError('Webhook URLs must strictly use HTTPS.');
      return;
    }

    setIsSubmitting(true);
    try {
      if (channelToEdit) {
        await updateChannel({
          id: channelToEdit.id,
          label: label.trim(),
          minSeverity,
          enabled,
          webhookUrl: webhookUrl.trim() || undefined,
        });
      } else {
        await addChannel({
          type,
          label: label.trim(),
          webhookUrl: webhookUrl.trim(),
          minSeverity,
        });
      }
      onClose();
    } catch (err: unknown) {
      if (err instanceof ApiError) {
        setError(getHumanErrorMessage(err.code, err.message));
      } else {
        setError('Failed to save alert channel.');
      }
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={channelToEdit ? 'Edit Alert Channel' : 'Add Webhook Alert Channel'}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={isSubmitting}>
            Cancel
          </Button>
          <Button onClick={handleSubmit} isLoading={isSubmitting}>
            {channelToEdit ? 'Save Changes' : 'Create Channel'}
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

        <div>
          <label htmlFor="channel-type" className="block text-sm font-medium text-slate-700 mb-1">
            Platform
          </label>
          <select
            id="channel-type"
            value={type}
            disabled={Boolean(channelToEdit)}
            onChange={(e) => setType(e.target.value as 'SLACK' | 'DISCORD')}
            className="w-full px-3 py-2 text-sm bg-white border border-slate-300 rounded-lg focus:ring-2 focus:ring-teal-500 disabled:bg-slate-50"
          >
            <option value="SLACK">Slack (Block Kit)</option>
            <option value="DISCORD">Discord (Rich Embed)</option>
          </select>
        </div>

        <Input
          label="Channel Label"
          placeholder="e.g. #pricing-alerts or Executive Discord"
          value={label}
          onChange={(e) => setLabel(e.target.value)}
          required
        />

        <Input
          label="Webhook URL"
          placeholder={type === 'SLACK' ? 'https://hooks.slack.com/services/...' : 'https://discord.com/api/webhooks/...'}
          value={webhookUrl}
          onChange={(e) => setWebhookUrl(e.target.value)}
          helperText={
            channelToEdit
              ? `Currently: ${channelToEdit.maskedWebhookUrl}. Leave blank to keep existing URL.`
              : 'Encrypted at rest with AES-256-GCM. Look-alike hosts are rejected.'
          }
          required={!channelToEdit}
        />

        <div>
          <label htmlFor="min-severity" className="block text-sm font-medium text-slate-700 mb-1">
            Minimum Trigger Severity
          </label>
          <select
            id="min-severity"
            value={minSeverity}
            onChange={(e) => setMinSeverity(e.target.value as Severity)}
            className="w-full px-3 py-2 text-sm bg-white border border-slate-300 rounded-lg focus:ring-2 focus:ring-teal-500"
          >
            <option value="HIGH">HIGH only (Recommended - minimal noise)</option>
            <option value="MEDIUM">MEDIUM and HIGH</option>
            <option value="LOW">LOW, MEDIUM, and HIGH (All changes)</option>
          </select>
        </div>

        {channelToEdit && (
          <label className="flex items-center gap-2 pt-2 text-sm text-slate-700 cursor-pointer">
            <input
              type="checkbox"
              checked={enabled}
              onChange={(e) => setEnabled(e.target.checked)}
              className="rounded text-teal-600 focus:ring-teal-500 w-4 h-4"
            />
            <span className="font-medium">Channel active and receiving outbound alerts</span>
          </label>
        )}
      </form>
    </Modal>
  );
}
