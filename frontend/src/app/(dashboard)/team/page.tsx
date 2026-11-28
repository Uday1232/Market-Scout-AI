'use client';

import React, { useState } from 'react';
import { Plus, Users, KeyRound, Trash2, Shield, CheckCircle2 } from 'lucide-react';
import { useTeam } from '@/lib/hooks/useTeam';
import { useAuth } from '@/lib/hooks/useAuth';
import { Header } from '@/components/layout/Header';
import { Card, CardHeader, CardContent } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Badge } from '@/components/ui/Badge';
import { Spinner } from '@/components/ui/Spinner';
import { ErrorBanner } from '@/components/ui/ErrorBanner';
import { Modal } from '@/components/ui/Modal';
import { CreateMemberModal } from '@/components/team/CreateMemberModal';
import { formatDate } from '@/lib/utils';
import { TeamMember } from '@/lib/types';
import { ApiError } from '@/lib/api/client';
import { getHumanErrorMessage } from '@/lib/api/errors';

export default function TeamPage() {
  const { user, isAdmin, canWrite, changePassword } = useAuth();
  const { members, isLoading, error, refetch, deleteMember } = useTeam(isAdmin);

  const [isCreateOpen, setIsCreateOpen] = useState(false);
  const [memberToDelete, setMemberToDelete] = useState<TeamMember | null>(null);
  const [isDeleting, setIsDeleting] = useState(false);

  // Change Password state
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [isChangingPassword, setIsChangingPassword] = useState(false);
  const [passwordSuccess, setPasswordSuccess] = useState(false);
  const [passwordError, setPasswordError] = useState<string | null>(null);

  async function confirmDeleteMember() {
    if (!memberToDelete) return;
    setIsDeleting(true);
    try {
      await deleteMember(memberToDelete.id);
      setMemberToDelete(null);
    } finally {
      setIsDeleting(false);
    }
  }

  async function handleChangePassword(e: React.FormEvent) {
    e.preventDefault();
    setPasswordError(null);
    setPasswordSuccess(false);

    if (newPassword.length < 12 || newPassword.length > 128) {
      setPasswordError('New password must be between 12 and 128 characters.');
      return;
    }

    if (newPassword !== confirmPassword) {
      setPasswordError('New passwords do not match.');
      return;
    }

    setIsChangingPassword(true);
    try {
      await changePassword({ currentPassword, newPassword });
      setPasswordSuccess(true);
      setCurrentPassword('');
      setNewPassword('');
      setConfirmPassword('');
    } catch (err: unknown) {
      if (err instanceof ApiError) {
        setPasswordError(getHumanErrorMessage(err.code, err.message));
      } else {
        setPasswordError('Failed to change password.');
      }
    } finally {
      setIsChangingPassword(false);
    }
  }

  return (
    <>
      <Header
        title="Team Members & Security Settings"
        action={
          canWrite ? (
            <Button onClick={() => setIsCreateOpen(true)} size="sm">
              <Plus className="w-4 h-4 mr-1" /> Add Member
            </Button>
          ) : undefined
        }
      />

      <div className="p-8 max-w-7xl mx-auto w-full space-y-8">
        {/* Section 1: Team Members (ADMIN only) */}
        {isAdmin && (
          <div className="space-y-4">
            <h2 className="text-base font-semibold text-slate-900 flex items-center gap-2">
              <Users className="w-5 h-5 text-teal-600" />
              Workspace Members
            </h2>

            {error && <ErrorBanner onRetry={refetch} message="Failed to load workspace members." />}

            {isLoading && (
              <div className="flex justify-center items-center py-12 bg-white rounded-xl border border-slate-200">
                <Spinner size="md" className="text-teal-600" />
              </div>
            )}

            {!isLoading && (
              <Card>
                <CardContent className="p-0">
                  <div className="overflow-x-auto">
                    <table className="w-full text-left text-xs border-collapse">
                      <thead>
                        <tr className="bg-slate-50/80 border-b border-slate-200 text-slate-500 font-medium">
                          <th className="py-3 px-6">Member Email</th>
                          <th className="py-3 px-4">Role</th>
                          <th className="py-3 px-4">Joined Date</th>
                          <th className="py-3 px-6 text-right">Actions</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100">
                        {members.map((m) => {
                          const isSelf = m.id === user?.id;

                          return (
                            <tr key={m.id} className="hover:bg-slate-50/50 transition-colors">
                              <td className="py-3.5 px-6 font-medium text-slate-900">
                                <div className="flex items-center gap-2">
                                  <span>{m.email}</span>
                                  {isSelf && (
                                    <span className="text-[10px] text-teal-600 bg-teal-50 border border-teal-200 px-1.5 py-0.2 rounded font-semibold">
                                      You
                                    </span>
                                  )}
                                </div>
                              </td>

                              <td className="py-3.5 px-4">
                                <Badge variant={m.role === 'ADMIN' ? 'purple' : 'default'}>{m.role}</Badge>
                              </td>

                              <td className="py-3.5 px-4 text-slate-500 font-mono text-[11px]">
                                {formatDate(m.createdAt)}
                              </td>

                              <td className="py-3.5 px-6 text-right">
                                {canWrite && !isSelf && (
                                  <button
                                    onClick={() => setMemberToDelete(m)}
                                    className="p-1 text-slate-400 hover:text-red-600 transition-colors cursor-pointer"
                                    aria-label={`Delete member ${m.email}`}
                                  >
                                    <Trash2 className="w-4 h-4" />
                                  </button>
                                )}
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
        )}

        {/* Section 2: Account Security & Password Change */}
        <div className="space-y-4">
          <h2 className="text-base font-semibold text-slate-900 flex items-center gap-2">
            <KeyRound className="w-5 h-5 text-teal-600" />
            Security & Authentication
          </h2>

          <Card className="max-w-xl">
            <CardHeader
              title="Change Password"
              description="Argon2id password hashing policy: 12 to 128 characters. Changing your password revokes all other active sessions."
            />
            <CardContent>
              <form onSubmit={handleChangePassword} className="space-y-4">
                {passwordError && (
                  <div role="alert" className="p-3 bg-red-50 border border-red-200 text-red-700 text-xs rounded-lg">
                    {passwordError}
                  </div>
                )}

                {passwordSuccess && (
                  <div
                    role="status"
                    className="p-3 bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs rounded-lg flex items-center gap-2"
                  >
                    <CheckCircle2 className="w-4 h-4 text-emerald-600 shrink-0" />
                    <span>Password updated successfully. Other active sessions have been revoked.</span>
                  </div>
                )}

                <Input
                  id="current-password"
                  label="Current Password"
                  type="password"
                  value={currentPassword}
                  onChange={(e) => setCurrentPassword(e.target.value)}
                  required
                />

                <Input
                  id="new-password"
                  label="New Password"
                  type="password"
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  helperText="12 to 128 characters. Must not equal your email or common passwords."
                  required
                />

                <Input
                  id="confirm-password"
                  label="Confirm New Password"
                  type="password"
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  required
                />

                <Button type="submit" isLoading={isChangingPassword}>
                  Update Password
                </Button>
              </form>
            </CardContent>
          </Card>
        </div>
      </div>

      {/* Create Member Modal */}
      <CreateMemberModal isOpen={isCreateOpen} onClose={() => setIsCreateOpen(false)} />

      {/* Delete Member Confirmation Modal */}
      <Modal
        isOpen={Boolean(memberToDelete)}
        onClose={() => setMemberToDelete(null)}
        title="Remove Member"
        footer={
          <>
            <Button variant="ghost" onClick={() => setMemberToDelete(null)} disabled={isDeleting}>
              Cancel
            </Button>
            <Button variant="danger" onClick={confirmDeleteMember} isLoading={isDeleting}>
              Remove Member
            </Button>
          </>
        }
      >
        <p className="text-sm text-slate-700">
          Are you sure you want to remove <strong>{memberToDelete?.email}</strong> from this workspace? They will
          immediately lose access.
        </p>
      </Modal>
    </>
  );
}
