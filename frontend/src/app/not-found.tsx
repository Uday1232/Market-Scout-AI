import Link from 'next/link';

export default function NotFound() {
  return (
    <div className="min-h-screen flex flex-col items-center justify-center p-6 bg-slate-50 text-slate-900">
      <h2 className="text-2xl font-bold mb-2">404 - Page Not Found</h2>
      <p className="text-slate-600 mb-6">Could not find requested resource</p>
      <Link
        href="/watchlist"
        className="px-4 py-2 bg-teal-600 text-white rounded-lg hover:bg-teal-700 transition"
      >
        Return to Watchlist
      </Link>
    </div>
  );
}
