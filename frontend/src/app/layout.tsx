import type { Metadata } from 'next';
import './globals.css';
import { Providers } from './providers';
import { headers } from 'next/headers';

export const metadata: Metadata = {
  title: 'MarketScout AI — Competitive Pricing Intelligence',
  description: 'Track competitor pricing changes reliably with zero false alarms and deterministic proof.',
};

export default async function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  // Reading headers enables dynamic rendering and binds nonce to dynamic scripts
  await headers();

  return (
    <html lang="en">
      <body className="min-h-screen bg-slate-50 text-slate-900 antialiased">
        <Providers>{children}</Providers>
      </body>
    </html>
  );
}
