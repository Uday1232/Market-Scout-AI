'use client';

import React, { useState } from 'react';
import { Plus, Bell, Send, Trash2, Edit2, ShieldCheck, CheckCircle2, AlertCircle } from 'lucide-react';
import { useAlertChannels } from '@/lib/hooks/useAlertChannels';
import { useAuth } from '@/lib/hooks/useAuth';
import { Header } from '@/components/layout/Header';
import { Card, CardHeader, CardContent } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { Badge, SeverityBadge } from '@/components/ui/Badge';
import { Spinner } from '@/components/ui/Spinner';
import { ErrorBanner } from '@/components/ui/ErrorBanner';
import { EmptyState } from '@/components/ui/EmptyState';
import { Modal } from '@/components/ui/Modal';
import { ChannelModal } from '@/components/alerts/ChannelModal';
import { AlertChannel } from '@/lib/types';
import { ApiError } from '@/lib/api/client';

export default function AlertsPage() {
  const { channels, isLoading, error, refetch, deleteChannel, testChannel } = useAlertChannels();
  const { canWrite } = useAuth();

  const [isModalOpen, setIsModalOpen] = useState(false);
  const [editingChannel, setEditingChannel] = useState<AlertChannel | null>(null);

  const [channelToDelete, setChannelToDelete] = useState<AlertChannel | null>(null);
  const [isDeleting, setIsDeleting] = useState(false);

  // Testing status map: channelId -> { testing: boolean; result?: string; isError?: boolean }
  const [testResults, setTestResults] = useState<Record<string, { testing: boolean; result?: string; isError?: boolean }>>({});

  async function handleSendTest(channelId: string) {
    setTestResults((prev) => ({ ...prev, [channelId]: { testing: true } }));

    try {
      const res = await testChannel(channelId);
      setTestResults((prev) => ({
        ...prev,
        [channelId]: { testing: false, result: `Success (HTTP ${res.statusCode})` },
      }));
    } catch (err: unknown) {
      let msg = 'Failed to deliver';
      if (err instanceof ApiError && err.status === 429) {
        msg = 'Rate limited (max 3/min)';
      }
      setTestResults((prev) => ({
        ...prev,
        [channelId]: { testing: false, result: msg, isError: true },
      }));
    }
  }

  async function confirmDelete() {
    if (!channelToDelete) return;
    setIsDeleting(true);
    try {
      await deleteChannel(channelToDelete.id);
      setChannelToDelete(null);
    } finally {
      setIsDeleting(false);
    }
  }

  return (
    <>
      <Header
        title="Outbound Alert Channels"
        action={
          canWrite ? (
            <Button
              onClick={() => {
                setEditingChannel(null);
                setIsModalOpen(true);
              }}
              size="sm"
            >
              <Plus className="w-4 h-4 mr-1" /> Add Channel
            </Button>
          ) : undefined
        }
      />

      <div className="p-8 max-w-7xl mx-auto w-full space-y-6">
        {/* Security / Architecture Card */}
        <div className="bg-slate-900 text-slate-100 rounded-xl p-5 shadow-xs flex items-start gap-4">
          <ShieldCheck className="w-6 h-6 text-teal-400 shrink-0 mt-0.5" />
          <div className="text-xs space-y-1">
            <h2 className="font-semibold text-white">Outbox Reliability & Mention Isolation</h2>
            <p className="text-slate-300 leading-relaxed">
              Alerts are reliably buffered in PostgreSQL via a transactional outbox with exponential backoff retries.
              Webhook URLs are encrypted at rest with AES-256-GCM. Outbound messages are sanitized to neutralize <code>@everyone</code> and link injection, and Discord payloads strictly specify <code>allowed_mentions: []</code>.
            </p>
          </div>
        </div>

        {error && <ErrorBanner onRetry={refetch} message="Failed to load alert channels." />}

        {isLoading && (
          <div className="flex justify-center items-center py-20">
            <Spinner size="lg" className="text-teal-600" />
          </div>
        )}

        {!isLoading && channels.length === 0 && (
          <EmptyState
            icon={<Bell className="w-12 h-12 text-slate-300" />}
            title="No alert channels configured"
            description="Add a Slack Block Kit or Discord webhook channel to receive instant notifications when confirmed competitor price changes occur."
            action={
              canWrite ? (
                <Button
                  onClick={() => {
                    setEditingChannel(null);
                    setIsModalOpen(true);
                  }}
                >
                  <Plus className="w-4 h-4 mr-1" /> Add your first channel
                </Button>
              ) : undefined
            }
          />
        )}

        {!isLoading && channels.length > 0 && (
          <Card>
            <CardHeader
              title={`Configured Channels (${channels.length} of 5 max)`}
              description="Outbound webhook endpoints scoped to this workspace."
            />
            <CardContent className="p-0">
              <div className="overflow-x-auto">
                <table className="w-full text-left text-xs border-collapse">
                  <thead>
                    <tr className="bg-slate-50/80 border-b border-slate-200 text-slate-500 font-medium">
                      <th className="py-3 px-6">Platform & Label</th>
                      <th className="py-3 px-4">Masked Destination</th>
                      <th className="py-3 px-4">Min Severity</th>
                      <th className="py-3 px-4">Status</th>
                      <th className="py-3 px-6 text-right">Actions</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {channels.map((ch) => {
                      const testState = testResults[ch.id];

                      return (
                        <tr key={ch.id} className="hover:bg-slate-50/50 transition-colors">
                          <td className="py-3.5 px-6">
                            <div className="flex items-center gap-2.5">
                              <span className="font-bold text-slate-900">{ch.label}</span>
                              <Badge variant="default" className="text-[10px]">
                                {ch.type}
                              </Badge>
                            </div>
                          </td>

                          <td className="py-3.5 px-4 font-mono text-[11px] text-slate-600">
                            {ch.maskedWebhookUrl}
                          </td>

                          <td className="py-3.5 px-4 whitespace-nowrap">
                            <SeverityBadge severity={ch.minSeverity} />
                          </td>

                          <td className="py-3.5 px-4">
                            <Badge variant={ch.enabled ? 'success' : 'default'}>
                              {ch.enabled ? 'Enabled' : 'Disabled'}
                            </Badge>
                          </td>

                          <td className="py-3.5 px-6 text-right whitespace-nowrap">
                            <div className="inline-flex items-center gap-2">
                              {testState?.result && (
                                <span
                                  className={`inline-flex items-center gap-1 text-[11px] font-medium mr-1 ${
                                    testState.isError ? 'text-red-600' : 'text-emerald-700'
                                  }`}
                                >
                                  {testState.isError ? (
                                    <AlertCircle className="w-3.5 h-3.5" />
                                  ) : (
                                    <CheckCircle2 className="w-3.5 h-3.5" />
                                  )}
                                  {testState.result}
                                </span>
                              )}

                              {canWrite && (
                                <>
                                  <Button
                                    variant="outline"
                                    size="sm"
                                    onClick={() => handleSendTest(ch.id)}
                                    disabled={testState?.testing}
                                    isLoading={testState?.testing}
                                    className="text-xs"
                                  >
                                    <Send className="w-3 h-3 mr-1 text-teal-600" /> Test
                                  </Button>

                                  <button
                                    onClick={() => {
                                      setEditingChannel(ch);
                                      setIsModalOpen(true);
                                    }}
                                    className="p-1.5 text-slate-400 hover:text-slate-700 transition-colors cursor-pointer"
                                    aria-label="Edit channel"
                                  >
                                    <Edit2 className="w-3.5 h-3.5" />
                                  </button>

                                  <button
                                    onClick={() => setChannelToDelete(ch)}
                                    className="p-1.5 text-slate-400 hover:text-red-600 transition-colors cursor-pointer"
                                    aria-label="Delete channel"
                                  >
                                    <Trash2 className="w-3.5 h-3.5" />
                                  </button>
                                </>
                              )}
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </CardContent>
          </Card>
        )}
      </div>

      {/* Add / Edit Channel Modal */}
      <ChannelModal
        isOpen={isModalOpen}
        onClose={() => {
          setIsModalOpen(false);
          setEditingChannel(null);
        }}
        channelToEdit={editingChannel}
      />

      {/* Delete Confirmation Modal */}
      <Modal
        isOpen={Boolean(channelToDelete)}
        onClose={() => setChannelToDelete(null)}
        title="Delete Alert Channel"
        footer={
          <>
            <Button variant="ghost" onClick={() => setChannelToDelete(null)} disabled={isDeleting}>
              Cancel
            </Button>
            <Button variant="danger" onClick={confirmDelete} isLoading={isDeleting}>
              Delete Channel
            </Button>
          </>
        }
      >
        <p className="text-sm text-slate-700">
          Are you sure you want to delete the alert channel <strong>{channelToDelete?.label}</strong>? Future change
          events will no longer be delivered to this webhook.
        </p>
      </Modal>
    </>
  );
}
