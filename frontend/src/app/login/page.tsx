'use client';

import React, { useState } from 'react';
import { Radar, AlertCircle } from 'lucide-react';
import { useAuth } from '@/lib/hooks/useAuth';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { getHumanErrorMessage } from '@/lib/api/errors';
import { ApiError } from '@/lib/api/client';

export default function LoginPage() {
  const { login, demoLogin, isLoggingIn, isDemoLoggingIn } = useAuth();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);

  async function handleLogin(e: React.FormEvent) {
    e.preventDefault();
    setError(null);

    if (!email.trim() || !password) {
      setError('Please enter both your email address and password.');
      return;
    }

    try {
      await login({ email: email.trim(), password });
    } catch (err: unknown) {
      if (err instanceof ApiError) {
        setError(getHumanErrorMessage(err.code, 'Invalid email or password.'));
      } else {
        setError('Invalid email or password.');
      }
    }
  }

  async function handleDemo() {
    setError(null);
    try {
      await demoLogin();
    } catch {
      setError('Unable to launch demo workspace right now. Please try again.');
    }
  }

  return (
    <div className="min-h-screen flex items-center justify-center p-4 bg-slate-900 text-slate-100">
      <div className="w-full max-w-md bg-white rounded-2xl shadow-2xl border border-slate-200/20 p-8 text-slate-800">
        {/* Brand Header */}
        <div className="flex flex-col items-center text-center mb-8">
          <div className="w-12 h-12 rounded-xl bg-teal-50 border border-teal-200 flex items-center justify-center text-teal-600 mb-3 shadow-xs">
            <Radar className="w-6 h-6 animate-pulse" />
          </div>
          <h1 className="text-xl font-bold tracking-tight text-slate-900">Sign in to MarketScout AI</h1>
          <p className="text-xs text-slate-500 mt-1">Autonomous competitive pricing intelligence</p>
        </div>

        {/* Error message */}
        {error && (
          <div
            role="alert"
            className="mb-6 p-3 rounded-lg bg-red-50 border border-red-200 text-red-700 text-xs flex items-center gap-2"
          >
            <AlertCircle className="w-4 h-4 shrink-0 text-red-600" />
            <span>{error}</span>
          </div>
        )}

        {/* Login Form */}
        <form onSubmit={handleLogin} className="space-y-4">
          <Input
            id="login-email"
            label="Email address"
            type="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            placeholder="admin@example.com"
            autoComplete="email"
            required
          />

          <Input
            id="login-password"
            label="Password"
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            placeholder="••••••••••••"
            autoComplete="current-password"
            required
          />

          <Button type="submit" className="w-full mt-2" isLoading={isLoggingIn}>
            Sign in
          </Button>
        </form>

        {/* Divider & Demo Button */}
        <div className="relative my-6 text-center">
          <div className="absolute inset-0 flex items-center">
            <div className="w-full border-t border-slate-200" />
          </div>
          <span className="relative bg-white px-3 text-[11px] font-medium text-slate-400 uppercase tracking-wider">
            or explore the product
          </span>
        </div>

        <Button
          type="button"
          variant="outline"
          onClick={handleDemo}
          className="w-full border-slate-300 text-slate-700 hover:bg-slate-50"
          isLoading={isDemoLoggingIn}
        >
          Try the demo (Read-only)
        </Button>

        <p className="mt-6 text-center text-[11px] text-slate-400">
          Strict session security: HttpOnly 256-bit cookie, zero local tokens, CSRF guarded.
        </p>
      </div>
    </div>
  );
}
