/** Browser session state.
 *
 * The API returns a 15-minute access token, kept here so requests can send it as a bearer
 * token, and sets a 30-day refresh token as an HttpOnly, SameSite=Strict cookie that this
 * code cannot read. When the access token expires, refreshSession() asks the API for a new
 * one. Signing out revokes the refresh token on the server. An idle timeout also signs the
 * user out so a shared computer is not left signed in.
 */
const TOKEN = 'rentmove_token';
const ROLE = 'rentmove_role';
const NAME = 'rentmove_name';
const EMAIL = 'rentmove_email';
const PROVIDER = 'rentmove_provider';
const LAST = 'rentmove_last_active';
const COOKIE_SECONDS = 7 * 24 * 60 * 60;
const DEFAULT_IDLE_MINUTES = 30;
const WARNING_MS = 2 * 60 * 1000;

function readCookie(name: string): string | null {
  const prefix = name + '=';
  for (const part of document.cookie.split(';')) {
    const trimmed = part.trim();
    if (trimmed.startsWith(prefix)) return decodeURIComponent(trimmed.slice(prefix.length));
  }
  return null;
}

function writeCookie(name: string, value: string, maxAgeSeconds: number): void {
  const secure = location.protocol === 'https:' ? '; Secure' : '';
  document.cookie = `${name}=${encodeURIComponent(value)}; Path=/; Max-Age=${maxAgeSeconds}; SameSite=Lax${secure}`;
}

function removeCookie(name: string): void {
  const secure = location.protocol === 'https:' ? '; Secure' : '';
  document.cookie = `${name}=; Path=/; Max-Age=0; SameSite=Lax${secure}`;
}

/** Allows short demo sessions when testing: localStorage.setItem('rentmove_idle_minutes','0.2'). */
export function idleLimitMs(): number {
  let minutes = DEFAULT_IDLE_MINUTES;
  try {
    const override = Number(localStorage.getItem('rentmove_idle_minutes'));
    if (Number.isFinite(override) && override > 0) minutes = override;
  } catch { /* storage may be unavailable */ }
  return Math.max(1000, minutes * 60 * 1000);
}

export function getToken(): string { return readCookie(TOKEN) || localStorage.getItem(TOKEN) || ''; }
export function getRole(): string { return readCookie(ROLE) || localStorage.getItem(ROLE) || ''; }
export function getName(): string { return readCookie(NAME) || localStorage.getItem('rentmove_name') || ''; }
export function getEmail(): string { return readCookie(EMAIL) || localStorage.getItem('rentmove_email') || ''; }
export function getProvider(): string { return readCookie(PROVIDER) || localStorage.getItem('rentmove_provider') || 'PASSWORD'; }

export function saveSession(token: string, role: string, name = '', email = '', provider = 'PASSWORD'): void {
  writeCookie(TOKEN, token, COOKIE_SECONDS);
  writeCookie(ROLE, role, COOKIE_SECONDS);
  writeCookie(NAME, name, COOKIE_SECONDS);
  writeCookie(EMAIL, email, COOKIE_SECONDS);
  writeCookie(PROVIDER, provider, COOKIE_SECONDS);
  localStorage.setItem(TOKEN, token);
  localStorage.setItem(ROLE, role);
  localStorage.setItem('rentmove_name', name);
  localStorage.setItem('rentmove_email', email);
  localStorage.setItem('rentmove_provider', provider);
  touch();
}

export function touch(): void {
  const now = String(Date.now());
  writeCookie(LAST, now, COOKIE_SECONDS);
  localStorage.setItem(LAST, now);
}

export function clearSession(): void {
  [TOKEN, ROLE, NAME, EMAIL, PROVIDER, LAST].forEach(removeCookie);
  [TOKEN, ROLE, 'rentmove_name', 'rentmove_email', 'rentmove_provider', LAST, 'rentmove_idle_minutes'].forEach(k => localStorage.removeItem(k));
}

/** Replaces the access token after a refresh. Not user activity, so the idle timer is left alone. */
function updateSession(token: string, role: string, name: string): void {
  writeCookie(TOKEN, token, COOKIE_SECONDS); writeCookie(ROLE, role, COOKIE_SECONDS); writeCookie(NAME, name, COOKIE_SECONDS);
  localStorage.setItem(TOKEN, token); localStorage.setItem(ROLE, role); localStorage.setItem('rentmove_name', name);
}

let refreshing: Promise<string | null> | null = null;
/** Gets a new access token using the refresh cookie. Concurrent callers share one request. */
export function refreshSession(): Promise<string | null> {
  refreshing ??= fetch('/api/auth/refresh', { method: 'POST', credentials: 'same-origin' })
    .then(r => r.ok ? r.json() : null)
    .then((x: { token: string; role: string; name: string } | null) => { if (!x) return null; updateSession(x.token, x.role, x.name); return x.token; })
    .catch(() => null)
    .finally(() => setTimeout(() => refreshing = null, 0));
  return refreshing;
}

/** Signs out: revokes the refresh token on the server, then forgets everything locally. */
export function endSession(): void {
  fetch('/api/auth/logout', { method: 'POST', credentials: 'same-origin', keepalive: true }).catch(() => {});
  clearSession();
}

export function lastActive(): number { return Number(readCookie(LAST) || localStorage.getItem(LAST) || 0); }

/** Watches for activity and warns before an idle logout. Returns a cleanup function. */
export function startSessionWatch(onExpire: () => void, onWarn: (secondsLeft: number) => void, onResume: () => void): () => void {
  if (!getToken()) return () => {};
  let lastActivity = 0;
  const activity = () => {
    const now = Date.now();
    if (now - lastActivity < 1000) return;
    lastActivity = now;
    touch();
    onResume();
  };
  const events: Array<keyof DocumentEventMap> = ['pointerdown', 'keydown', 'scroll', 'wheel', 'touchstart', 'focus'];
  events.forEach((event) => document.addEventListener(event, activity, { passive: true, capture: true }));
  const tick = () => {
    if (!getToken()) return;
    const elapsed = Date.now() - lastActive();
    const remaining = idleLimitMs() - elapsed;
    if (elapsed >= idleLimitMs()) onExpire();
    else if (remaining <= WARNING_MS) onWarn(Math.max(1, Math.ceil(remaining / 1000)));
    else onResume();
  };
  const interval = window.setInterval(tick, 1000);
  touch();
  return () => {
    events.forEach((event) => document.removeEventListener(event, activity, { capture: true } as EventListenerOptions));
    window.clearInterval(interval);
  };
}
