'use client';

import React, { useState } from 'react';
import { Copy, Check, AlertTriangle } from 'lucide-react';
import { Modal } from '@/components/ui/Modal';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { useTeam } from '@/lib/hooks/useTeam';
import { ApiError } from '@/lib/api/client';
import { getHumanErrorMessage } from '@/lib/api/errors';

interface CreateMemberModalProps {
  isOpen: boolean;
  onClose: () => void;
}

export function CreateMemberModal({ isOpen, onClose }: CreateMemberModalProps) {
  const { createMember } = useTeam();

  const [email, setEmail] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // One-time password state
  const [generatedPassword, setGeneratedPassword] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);

    if (!email.trim()) {
      setError('Please provide an email address.');
      return;
    }

    setIsSubmitting(true);
    try {
      const res = await createMember({ email: email.trim(), role: 'VIEWER' });
      if (res.oneTimePassword) {
        setGeneratedPassword(res.oneTimePassword);
      } else {
        handleClose();
      }
    } catch (err: unknown) {
      if (err instanceof ApiError) {
        setError(getHumanErrorMessage(err.code, err.message));
      } else {
        setError('Failed to create team member.');
      }
    } finally {
      setIsSubmitting(false);
    }
  }

  function handleCopy() {
    if (!generatedPassword) return;
    navigator.clipboard.writeText(generatedPassword);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  }

  function handleClose() {
    setEmail('');
    setGeneratedPassword(null);
    setCopied(false);
    setError(null);
    onClose();
  }

  // If one-time password was generated, display the special OTP modal view
  if (generatedPassword) {
    return (
      <Modal
        isOpen={isOpen}
        onClose={handleClose}
        title="Temporary Password Generated"
        footer={<Button onClick={handleClose}>Done</Button>}
      >
        <div className="space-y-4">
          <div className="p-3 bg-amber-50 border border-amber-200 rounded-lg flex items-start gap-2.5 text-xs text-amber-800">
            <AlertTriangle className="w-4 h-4 text-amber-600 shrink-0 mt-0.5" />
            <span>
              <strong>Copy this password now.</strong> For security, it is hashed with Argon2id and will never be shown again.
            </span>
          </div>

          <div>
            <label className="block text-xs font-semibold text-slate-700 uppercase tracking-wider mb-1.5">
              One-Time Password for {email}
            </label>
            <div className="flex items-center gap-2">
              <input
                type="text"
                readOnly
                value={generatedPassword}
                className="w-full px-3 py-2 bg-slate-50 border border-slate-300 rounded-lg font-mono text-sm text-slate-900 select-all"
              />
              <Button variant="outline" size="md" onClick={handleCopy}>
                {copied ? <Check className="w-4 h-4 text-emerald-600" /> : <Copy className="w-4 h-4" />}
                {copied ? 'Copied' : 'Copy'}
              </Button>
            </div>
          </div>
        </div>
      </Modal>
    );
  }

  return (
    <Modal
      isOpen={isOpen}
      onClose={handleClose}
      title="Add Team Member"
      footer={
        <>
          <Button variant="ghost" onClick={handleClose} disabled={isSubmitting}>
            Cancel
          </Button>
          <Button onClick={handleSubmit} isLoading={isSubmitting}>
            Create Member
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
          label="Email Address"
          type="email"
          placeholder="colleague@example.com"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          required
        />

        <div className="p-3 bg-slate-50 border border-slate-200 rounded-lg text-xs text-slate-600">
          New members are assigned the <strong>VIEWER</strong> role with read-only access to competitors, dashboard metrics, and change feeds.
        </div>
      </form>
    </Modal>
  );
}
