'use client';

import React, { useState } from 'react';
import { Plus, Trash2, Globe, ExternalLink, ShieldAlert } from 'lucide-react';
import { useCompetitors } from '@/lib/hooks/useCompetitors';
import { useAuth } from '@/lib/hooks/useAuth';
import { Header } from '@/components/layout/Header';
import { Card, CardHeader, CardContent } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { Spinner } from '@/components/ui/Spinner';
import { ErrorBanner } from '@/components/ui/ErrorBanner';
import { EmptyState } from '@/components/ui/EmptyState';
import { StatusPill } from '@/components/watchlist/StatusPill';
import { ScanButton } from '@/components/watchlist/ScanButton';
import { AddCompetitorModal } from '@/components/watchlist/AddCompetitorModal';
import { AddUrlModal } from '@/components/watchlist/AddUrlModal';
import { Modal } from '@/components/ui/Modal';
import { isSafeHttpsUrl, formatDate } from '@/lib/utils';

export default function WatchlistPage() {
  const { competitors, isLoading, error, refetch, deleteCompetitor, deleteUrl } = useCompetitors();
  const { canWrite } = useAuth();

  const [isAddCompOpen, setIsAddCompOpen] = useState(false);
  const [activeCompForUrl, setActiveCompForUrl] = useState<{ id: string; name: string } | null>(null);

  // Deletion confirmation modals
  const [compToDelete, setCompToDelete] = useState<{ id: string; name: string } | null>(null);
  const [urlToDelete, setUrlToDelete] = useState<{ id: string; url: string } | null>(null);
  const [isDeleting, setIsDeleting] = useState(false);

  async function confirmDeleteCompetitor() {
    if (!compToDelete) return;
    setIsDeleting(true);
    try {
      await deleteCompetitor(compToDelete.id);
      setCompToDelete(null);
    } finally {
      setIsDeleting(false);
    }
  }

  async function confirmDeleteUrl() {
    if (!urlToDelete) return;
    setIsDeleting(true);
    try {
      await deleteUrl(urlToDelete.id);
      setUrlToDelete(null);
    } finally {
      setIsDeleting(false);
    }
  }

  return (
    <>
      <Header
        title="Competitor Watchlist"
        action={
          canWrite ? (
            <Button onClick={() => setIsAddCompOpen(true)} size="sm">
              <Plus className="w-4 h-4 mr-1" /> Add Competitor
            </Button>
          ) : undefined
        }
      />

      <div className="p-8 max-w-7xl mx-auto w-full space-y-6">
        {error && <ErrorBanner onRetry={refetch} message="Failed to load competitor watchlist." />}

        {isLoading && (
          <div className="flex items-center justify-center py-24">
            <Spinner size="lg" className="text-teal-600" />
          </div>
        )}

        {!isLoading && competitors.length === 0 && (
          <EmptyState
            icon={<Globe className="w-12 h-12 text-slate-300" />}
            title="No competitors monitored yet"
            description="Add competitor pricing pages to begin autonomous crawling, consensus extraction, and change tracking."
            action={
              canWrite ? (
                <Button onClick={() => setIsAddCompOpen(true)}>
                  <Plus className="w-4 h-4 mr-1" /> Add your first competitor
                </Button>
              ) : undefined
            }
          />
        )}

        {!isLoading &&
          competitors.map((comp) => (
            <Card key={comp.id}>
              <CardHeader
                title={comp.name}
                description={comp.domain}
                action={
                  <div className="flex items-center gap-2">
                    {canWrite && (
                      <>
                        <Button
                          variant="outline"
                          size="sm"
                          onClick={() => setActiveCompForUrl({ id: comp.id, name: comp.name })}
                        >
                          <Plus className="w-3.5 h-3.5 mr-1" /> Add URL
                        </Button>
                        <Button
                          variant="ghost"
                          size="sm"
                          onClick={() => setCompToDelete({ id: comp.id, name: comp.name })}
                          className="text-slate-400 hover:text-red-600"
                          aria-label={`Delete competitor ${comp.name}`}
                        >
                          <Trash2 className="w-4 h-4" />
                        </Button>
                      </>
                    )}
                  </div>
                }
              />

              <CardContent className="p-0">
                {comp.urls.length === 0 ? (
                  <div className="p-6 text-center text-xs text-slate-400">
                    No pricing pages registered for this competitor.
                  </div>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-left text-xs border-collapse">
                      <thead>
                        <tr className="bg-slate-50/80 border-b border-slate-200 text-slate-500 font-medium">
                          <th className="py-3 px-6">Page URL</th>
                          <th className="py-3 px-4">Status</th>
                          <th className="py-3 px-4">Frequency</th>
                          <th className="py-3 px-4">Last Crawled</th>
                          <th className="py-3 px-6 text-right">Actions</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100">
                        {comp.urls.map((u) => {
                          const isSafeLink = isSafeHttpsUrl(u.url);

                          return (
                            <tr key={u.id} className="hover:bg-slate-50/50 transition-colors">
                              <td className="py-3.5 px-6 max-w-md truncate font-mono text-[11px] text-slate-700">
                                {isSafeLink ? (
                                  <a
                                    href={u.url}
                                    target="_blank"
                                    rel="noopener noreferrer"
                                    className="inline-flex items-center gap-1.5 text-teal-700 hover:underline"
                                  >
                                    <span>{u.url}</span>
                                    <ExternalLink className="w-3 h-3 shrink-0 text-slate-400" />
                                  </a>
                                ) : (
                                  <span>{u.url}</span>
                                )}
                              </td>

                              <td className="py-3.5 px-4 whitespace-nowrap">
                                <StatusPill status={u.status} />
                              </td>

                              <td className="py-3.5 px-4 text-slate-600 uppercase text-[10px] font-mono">
                                {u.scanFrequency}
                              </td>

                              <td className="py-3.5 px-4 text-slate-500 whitespace-nowrap">
                                {formatDate(u.lastCrawledAt)}
                              </td>

                              <td className="py-3.5 px-6 text-right whitespace-nowrap">
                                <div className="inline-flex items-center gap-2">
                                  {canWrite && <ScanButton urlId={u.id} />}
                                  {canWrite && (
                                    <button
                                      onClick={() => setUrlToDelete({ id: u.id, url: u.url })}
                                      className="p-1 text-slate-400 hover:text-red-600 transition-colors cursor-pointer"
                                      aria-label="Delete URL"
                                    >
                                      <Trash2 className="w-3.5 h-3.5" />
                                    </button>
                                  )}
                                </div>
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>
                )}
              </CardContent>
            </Card>
          ))}
      </div>

      {/* Add Competitor Modal */}
      <AddCompetitorModal isOpen={isAddCompOpen} onClose={() => setIsAddCompOpen(false)} />

      {/* Add URL Modal */}
      <AddUrlModal
        isOpen={Boolean(activeCompForUrl)}
        onClose={() => setActiveCompForUrl(null)}
        competitorId={activeCompForUrl?.id || null}
        competitorName={activeCompForUrl?.name || ''}
      />

      {/* Delete Competitor Confirmation */}
      <Modal
        isOpen={Boolean(compToDelete)}
        onClose={() => setCompToDelete(null)}
        title="Delete Competitor"
        footer={
          <>
            <Button variant="ghost" onClick={() => setCompToDelete(null)} disabled={isDeleting}>
              Cancel
            </Button>
            <Button variant="danger" onClick={confirmDeleteCompetitor} isLoading={isDeleting}>
              Delete Competitor
            </Button>
          </>
        }
      >
        <p className="text-sm text-slate-700">
          Are you sure you want to delete <strong>{compToDelete?.name}</strong>? This will permanently delete all its
          monitored URLs, snapshots, baseline price points, and historical change events.
        </p>
      </Modal>

      {/* Delete URL Confirmation */}
      <Modal
        isOpen={Boolean(urlToDelete)}
        onClose={() => setUrlToDelete(null)}
        title="Delete Monitored URL"
        footer={
          <>
            <Button variant="ghost" onClick={() => setUrlToDelete(null)} disabled={isDeleting}>
              Cancel
            </Button>
            <Button variant="danger" onClick={confirmDeleteUrl} isLoading={isDeleting}>
              Delete URL
            </Button>
          </>
        }
      >
        <p className="text-sm text-slate-700">
          Are you sure you want to stop monitoring <code>{urlToDelete?.url}</code>?
        </p>
      </Modal>
    </>
  );
}
