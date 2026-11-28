import { NextRequest, NextResponse } from 'next/server';

export function middleware(request: NextRequest) {
  const nonce = Buffer.from(crypto.randomUUID()).toString('base64');
  const pathname = request.nextUrl.pathname;

  // Strict CSP from section 9.3 with per-request nonce
  const cspHeader = `
    default-src 'self';
    script-src 'self' 'nonce-${nonce}' 'unsafe-inline' ${process.env.NODE_ENV === 'development' ? "'unsafe-eval'" : ''};
    style-src 'self' 'unsafe-inline';
    img-src 'self' data:;
    connect-src 'self';
    frame-ancestors 'none';
    base-uri 'none';
    form-action 'self';
  `.replace(/\s{2,}/g, ' ').trim();

  // Authentication check for protected routes (UX only, backend enforces)
  const isPublicRoute =
    pathname.startsWith('/login') ||
    pathname.startsWith('/api') ||
    pathname.startsWith('/_next') ||
    pathname.includes('.');

  const hasSession =
    request.cookies.has('ms_session') ||
    request.cookies.has('__Host-ms_session');

  if (!isPublicRoute && !hasSession) {
    const loginUrl = new URL('/login', request.url);
    const response = NextResponse.redirect(loginUrl);
    applySecurityHeaders(response, cspHeader, nonce);
    return response;
  }

  // If on login page with active session, redirect to watchlist
  if (pathname === '/login' && hasSession) {
    const watchlistUrl = new URL('/watchlist', request.url);
    const response = NextResponse.redirect(watchlistUrl);
    applySecurityHeaders(response, cspHeader, nonce);
    return response;
  }

  // Forward request with nonce in header for layout/components
  const requestHeaders = new Headers(request.headers);
  requestHeaders.set('x-nonce', nonce);
  requestHeaders.set('Content-Security-Policy', cspHeader);

  const response = NextResponse.next({
    request: {
      headers: requestHeaders,
    },
  });

  applySecurityHeaders(response, cspHeader, nonce);
  return response;
}

function applySecurityHeaders(response: NextResponse, csp: string, nonce: string) {
  response.headers.set('Content-Security-Policy', csp);
  response.headers.set('Strict-Transport-Security', 'max-age=63072000; includeSubDomains');
  response.headers.set('X-Content-Type-Options', 'nosniff');
  response.headers.set('Referrer-Policy', 'no-referrer');
  response.headers.set('Permissions-Policy', 'camera=(), microphone=(), geolocation=()');
  response.headers.set('Cross-Origin-Opener-Policy', 'same-origin');
}

export const config = {
  matcher: [
    /*
     * Match all request paths except for the ones starting with:
     * - _next/static (static files)
     * - _next/image (image optimization files)
     * - favicon.ico (favicon file)
     */
    '/((?!_next/static|_next/image|favicon.ico).*)',
  ],
};
