import React from 'react';
import { AlertCircle, RefreshCw } from 'lucide-react';
import { Button } from './Button';

interface ErrorBannerProps {
  message?: string;
  onRetry?: () => void;
  className?: string;
}

export function ErrorBanner({ message = 'An error occurred while loading data.', onRetry, className }: ErrorBannerProps) {
  return (
    <div
      role="alert"
      className={`flex items-center justify-between p-4 bg-red-50 border border-red-200 rounded-xl text-red-800 text-sm ${className || ''}`}
    >
      <div className="flex items-center gap-3">
        <AlertCircle className="w-5 h-5 text-red-600 shrink-0" />
        <span className="font-medium">{message}</span>
      </div>
      {onRetry && (
        <Button variant="outline" size="sm" onClick={onRetry} className="bg-white border-red-200 text-red-800 hover:bg-red-50">
          <RefreshCw className="w-3.5 h-3.5 mr-1" /> Retry
        </Button>
      )}
    </div>
  );
}
