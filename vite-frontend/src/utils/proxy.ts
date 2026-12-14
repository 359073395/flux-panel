export interface ParsedProxyEntry {
  protocol: 'socks5' | 'http';
  host: string;
  port: number;
  username: string;
  password: string;
}

const IPV4_REGEX = /^(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)(\.(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)){3}$/;
const IPV6_BRACKETED_REGEX = /^\[[0-9a-fA-F:]+\]$/;
const DOMAIN_REGEX = /^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(\.[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$/;

function isValidHost(host: string): boolean {
  if (!host) return false;
  if (IPV4_REGEX.test(host)) return true;
  if (IPV6_BRACKETED_REGEX.test(host)) return true;
  if (host.includes(':') && !host.startsWith('[')) {
    return /^[0-9a-fA-F:]+$/.test(host);
  }
  return DOMAIN_REGEX.test(host);
}

function safeDecode(val: string): string {
  try {
    return decodeURIComponent(val);
  } catch {
    return val;
  }
}

export function formatHostPort(host: string, port?: number): string {
  const clean = host.trim();
  if (/^\[.*\]:\d+$/.test(clean)) {
    return clean;
  }
  const colonCount = (clean.match(/:/g) || []).length;
  if (colonCount === 1 && /:\d+$/.test(clean)) {
    return clean;
  }
  if (!port) return clean;
  if (clean.includes(':') && !clean.startsWith('[')) {
    return `[${clean}]:${port}`;
  }
  return `${clean}:${port}`;
}

/**
 * Parses a single proxy line in any common format:
 * - socks5://user:pass@ip:port / http://user:pass@ip:port
 * - socks5://ip:port / http://ip:port
 * - ip:port:user:pass
 * - user:pass@ip:port
 * - ip:port
 */
export function parseProxyLine(
  rawLine: string,
  defaultProtocol: 'socks5' | 'http' = 'socks5'
): ParsedProxyEntry | null {
  const line = rawLine.trim();
  if (!line) return null;

  let protocol: 'socks5' | 'http' = defaultProtocol;
  let rest = line;

  const schemeIdx = line.indexOf('://');
  if (schemeIdx > 0) {
    const scheme = line.slice(0, schemeIdx).trim().toLowerCase();
    if (scheme === 'socks' || scheme === 'socks5' || scheme === 'socks5h') {
      protocol = 'socks5';
    } else if (scheme === 'http' || scheme === 'https') {
      protocol = 'http';
    } else {
      return null;
    }
    rest = line.slice(schemeIdx + 3).trim();
  }

  if (rest.endsWith('/')) {
    rest = rest.slice(0, -1);
  }

  let username = '';
  let password = '';
  let hostPort = rest;

  const atIdx = rest.lastIndexOf('@');
  if (atIdx >= 0) {
    const authPart = rest.slice(0, atIdx);
    hostPort = rest.slice(atIdx + 1);
    const colonIdx = authPart.indexOf(':');
    if (colonIdx >= 0) {
      username = safeDecode(authPart.slice(0, colonIdx));
      password = safeDecode(authPart.slice(colonIdx + 1));
    } else {
      username = safeDecode(authPart);
    }
  } else if (schemeIdx < 0 && !rest.startsWith('[')) {
    const parts = rest.split(':');
    if (parts.length >= 3) {
      const maybePort = Number(parts[1]);
      if (Number.isInteger(maybePort) && maybePort >= 1 && maybePort <= 65535) {
        hostPort = `${parts[0]}:${maybePort}`;
        username = parts[2] || '';
        password = parts.slice(3).join(':') || '';
      }
    }
  }

  let host = '';
  let portStr = '';
  if (hostPort.startsWith('[')) {
    const closeIdx = hostPort.indexOf(']');
    if (closeIdx < 1 || hostPort[closeIdx + 1] !== ':') return null;
    host = hostPort.slice(1, closeIdx);
    portStr = hostPort.slice(closeIdx + 2);
  } else {
    const lastColon = hostPort.lastIndexOf(':');
    if (lastColon <= 0) return null;
    host = hostPort.slice(0, lastColon).trim();
    portStr = hostPort.slice(lastColon + 1).trim();
  }

  const port = Number(portStr);
  if (!isValidHost(host) || !Number.isInteger(port) || port < 1 || port > 65535) {
    return null;
  }

  return { protocol, host, port, username, password };
}

export function serializeProxyEntry(entry: ParsedProxyEntry, encodeAuth = true): string {
  const hp = formatHostPort(entry.host, entry.port);
  if (entry.username) {
    const u = encodeAuth ? encodeURIComponent(entry.username) : entry.username;
    const p = encodeAuth ? encodeURIComponent(entry.password || '') : (entry.password || '');
    return `${entry.protocol}://${u}:${p}@${hp}`;
  }
  return `${entry.protocol}://${hp}`;
}

/**
 * Decodes URL-encoded user:pass for human-readable display/editing in forms.
 */
export function toEditableProxyLine(storedEntry: string): string {
  const parsed = parseProxyLine(storedEntry);
  if (!parsed) return storedEntry;
  return serializeProxyEntry(parsed, false);
}

/**
 * Masks upstream password when rendering cards.
 */
export function formatProxyDisplay(storedEntry: string): string {
  const parsed = parseProxyLine(storedEntry);
  if (!parsed) return storedEntry;
  const hp = formatHostPort(parsed.host, parsed.port);
  if (parsed.username) {
    const masked = parsed.password ? '***' : '';
    return `${parsed.protocol}://${parsed.username}${masked ? ':' + masked : ''}@${hp}`;
  }
  return `${parsed.protocol}://${hp}`;
}

export function buildEntryProxyUrl(
  ip: string,
  port: number,
  inProtocol?: string,
  inUser?: string,
  inPass?: string
): string {
  const scheme = inProtocol === 'http' ? 'http' : 'socks5';
  const hp = formatHostPort(ip, port);
  if (inUser && inUser.trim()) {
    const u = inUser.trim();
    const p = inPass || '';
    return `${scheme}://${u}:${p}@${hp}`;
  }
  return `${scheme}://${hp}`;
}

export function getInProtocolLabel(inProtocol?: string): string {
  switch (inProtocol) {
    case 'socks5':
      return 'SOCKS5';
    case 'http':
      return 'HTTP';
    case 'auto':
    default:
      return 'SOCKS5/HTTP';
  }
}

export function isValidPlainEndpoint(addr: string): boolean {
  const trimmed = addr.trim();
  if (!trimmed || trimmed.includes('://') || trimmed.includes('@')) return false;
  let host = '';
  let portStr = '';
  if (trimmed.startsWith('[')) {
    const closeIdx = trimmed.indexOf(']');
    if (closeIdx < 1 || trimmed[closeIdx + 1] !== ':') return false;
    host = trimmed.slice(1, closeIdx);
    portStr = trimmed.slice(closeIdx + 2);
  } else {
    const colonCount = (trimmed.match(/:/g) || []).length;
    if (colonCount !== 1) return false;
    const idx = trimmed.indexOf(':');
    host = trimmed.slice(0, idx);
    portStr = trimmed.slice(idx + 1);
  }
  const port = Number(portStr);
  return isValidHost(host) && Number.isInteger(port) && port >= 1 && port <= 65535;
}
