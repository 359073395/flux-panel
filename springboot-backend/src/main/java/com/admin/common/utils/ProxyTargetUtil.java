package com.admin.common.utils;

import lombok.AllArgsConstructor;
import lombok.Data;
import org.apache.commons.lang3.StringUtils;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Parses and normalizes upstream SOCKS5/HTTP proxy targets and plain host:port targets.
 */
public final class ProxyTargetUtil {

    private ProxyTargetUtil() {
    }

    @Data
    @AllArgsConstructor
    public static class ProxyTarget {
        private String protocol; // "socks5" or "http"
        private String host;
        private int port;
        private String username;
        private String password;

        public String getHostPort() {
            if (host != null && host.contains(":") && !host.startsWith("[")) {
                return "[" + host + "]:" + port;
            }
            return host + ":" + port;
        }

        public String toNormalizedUri() {
            String hostPort = getHostPort();
            if (StringUtils.isNotBlank(username)) {
                String encUser = URLEncoder.encode(username, StandardCharsets.UTF_8);
                String encPass = URLEncoder.encode(password != null ? password : "", StandardCharsets.UTF_8);
                return protocol + "://" + encUser + ":" + encPass + "@" + hostPort;
            }
            return protocol + "://" + hostPort;
        }
    }

    /**
     * Parses a single upstream proxy entry.
     * Supported formats:
     * - socks5://user:pass@host:port / http://user:pass@host:port / socks://...
     * - socks5://host:port / http://host:port
     * - host:port:user:pass (defaults to socks5)
     * - user:pass@host:port (defaults to socks5)
     * - host:port (defaults to socks5)
     */
    public static ProxyTarget parseProxyEntry(String rawEntry) {
        if (StringUtils.isBlank(rawEntry)) {
            throw new IllegalArgumentException("代理地址不能为空");
        }
        String entry = rawEntry.trim();

        String protocol = "socks5";
        String remainder = entry;

        int schemeIdx = entry.indexOf("://");
        if (schemeIdx > 0) {
            String scheme = entry.substring(0, schemeIdx).trim().toLowerCase(Locale.ROOT);
            if ("socks".equals(scheme) || "socks5".equals(scheme) || "socks5h".equals(scheme)) {
                protocol = "socks5";
            } else if ("http".equals(scheme) || "https".equals(scheme)) {
                protocol = "http";
            } else {
                throw new IllegalArgumentException("不支持的上游代理协议: " + scheme + "（仅支持 socks5 或 http）");
            }
            remainder = entry.substring(schemeIdx + 3).trim();
        }

        // Strip optional trailing slash
        if (remainder.endsWith("/")) {
            remainder = remainder.substring(0, remainder.length() - 1);
        }

        String user = null;
        String pass = null;
        String hostPortPart = remainder;

        int atIdx = remainder.lastIndexOf('@');
        if (atIdx >= 0) {
            String userInfo = remainder.substring(0, atIdx);
            hostPortPart = remainder.substring(atIdx + 1);
            int colonIdx = userInfo.indexOf(':');
            if (colonIdx >= 0) {
                user = urlDecodeSafe(userInfo.substring(0, colonIdx));
                pass = urlDecodeSafe(userInfo.substring(colonIdx + 1));
            } else {
                user = urlDecodeSafe(userInfo);
                pass = "";
            }
        } else if (schemeIdx < 0 && !remainder.startsWith("[")) {
            // Check host:port:user:pass format (only when not IPv6 bracketed and no scheme/at-sign)
            String[] colonParts = remainder.split(":", 4);
            if (colonParts.length >= 3) {
                int parsedPort = parsePort(colonParts[1]);
                if (parsedPort > 0) {
                    hostPortPart = colonParts[0] + ":" + parsedPort;
                    user = colonParts[2];
                    pass = colonParts.length == 4 ? colonParts[3] : "";
                }
            }
        }

        String host = extractHost(hostPortPart);
        int port = extractPort(hostPortPart);
        if (StringUtils.isBlank(host) || port < 1 || port > 65535) {
            throw new IllegalArgumentException("代理地址格式错误: " + rawEntry);
        }

        return new ProxyTarget(protocol, host, port, user, pass);
    }

    public static List<ProxyTarget> parseProxyList(String remoteAddr) {
        if (StringUtils.isBlank(remoteAddr)) {
            throw new IllegalArgumentException("远程代理地址不能为空");
        }
        String[] lines = remoteAddr.split("[\\r\\n]+");
        List<ProxyTarget> targets = new ArrayList<>();
        for (String line : lines) {
            if (StringUtils.isBlank(line)) {
                continue;
            }
            String[] parts = line.split(",");
            StringBuilder buffer = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                if (buffer.length() > 0) {
                    buffer.append(",");
                }
                buffer.append(parts[i]);
                String candidate = buffer.toString().trim();
                try {
                    ProxyTarget parsed = parseProxyEntry(candidate);
                    targets.add(parsed);
                    buffer.setLength(0);
                } catch (IllegalArgumentException e) {
                    if (i == parts.length - 1) {
                        throw e;
                    }
                }
            }
        }
        if (targets.isEmpty()) {
            throw new IllegalArgumentException("远程代理地址不能为空");
        }
        return targets;
    }

    public static String normalizeProxyRemoteAddr(String remoteAddr) {
        List<ProxyTarget> targets = parseProxyList(remoteAddr);
        List<String> normalized = new ArrayList<>(targets.size());
        for (ProxyTarget target : targets) {
            normalized.add(target.toNormalizedUri());
        }
        return String.join(",", normalized);
    }

    public static String extractHost(String address) {
        if (StringUtils.isBlank(address)) {
            return null;
        }
        String s = address.trim();
        if (s.contains("://")) {
            try {
                ProxyTarget t = parseProxyEntry(s);
                return t.getHost();
            } catch (Exception ignored) {
                // fallback below
            }
        }
        int atIdx = s.lastIndexOf('@');
        if (atIdx >= 0) {
            s = s.substring(atIdx + 1);
        }
        if (s.startsWith("[")) {
            int closeBracket = s.indexOf(']');
            if (closeBracket > 1) {
                return s.substring(1, closeBracket);
            }
        }
        int lastColon = s.lastIndexOf(':');
        if (lastColon > 0) {
            return s.substring(0, lastColon);
        }
        return s;
    }

    public static int extractPort(String address) {
        if (StringUtils.isBlank(address)) {
            return -1;
        }
        String s = address.trim();
        if (s.contains("://")) {
            try {
                URI uri = URI.create(s);
                if (uri.getPort() > 0) {
                    return uri.getPort();
                }
            } catch (Exception ignored) {
                // fallback below
            }
        }
        int atIdx = s.lastIndexOf('@');
        if (atIdx >= 0) {
            s = s.substring(atIdx + 1);
        }
        if (s.startsWith("[")) {
            int closeBracket = s.indexOf(']');
            if (closeBracket > 1 && closeBracket + 1 < s.length() && s.charAt(closeBracket + 1) == ':') {
                return parsePort(s.substring(closeBracket + 2));
            }
            return -1;
        }
        int lastColon = s.lastIndexOf(':');
        if (lastColon > 0 && lastColon + 1 < s.length()) {
            return parsePort(s.substring(lastColon + 1));
        }
        return -1;
    }

    private static int parsePort(String portStr) {
        try {
            int p = Integer.parseInt(portStr.trim());
            return (p >= 1 && p <= 65535) ? p : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String urlDecodeSafe(String val) {
        if (val == null) {
            return null;
        }
        try {
            return URLDecoder.decode(val, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return val;
        }
    }
}
