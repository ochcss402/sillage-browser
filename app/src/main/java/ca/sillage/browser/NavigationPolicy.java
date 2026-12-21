package ca.sillage.browser;

import java.net.IDN;
import java.net.URI;
import java.net.URLEncoder;
import java.util.Locale;
import java.io.UnsupportedEncodingException;

/** Central, non-configurable domain policy. Match host boundaries, not arbitrary substrings. */
public final class NavigationPolicy {
    private NavigationPolicy() {}
    public enum Decision { ALLOW, BLOCKED, UNSUPPORTED }
    private static final String[] BLOCKED_DOMAINS = {
        "reddit.com", "redd.it", "redditmedia.com", "redditstatic.com", "reddit.app.link",
        "facebook.com", "facebook.net", "fb.com", "fb.me", "fb.watch", "fbcdn.net",
        "messenger.com", "m.me", "facebookmail.com"
    };

    public static String host(String url) {
        try {
            URI uri = new URI(url);
            String authority = uri.getRawAuthority();
            if (authority == null || authority.indexOf('@') >= 0 || authority.contains("%")) return "";
            String host = uri.getHost();
            if (host == null) { // Unicode domain names: normalize to ASCII before validation.
                if (authority.contains(":") || authority.contains("[") || authority.contains("]")) return "";
                host = authority;
            }
            if (host.startsWith("[") && host.endsWith("]")) return host.toLowerCase(Locale.ROOT);
            host = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
            while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
            return host;
        } catch (Exception ignored) { return ""; }
    }

    public static boolean blockedHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String normalized;
        try { normalized = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT); }
        catch (Exception e) { return false; }
        while (normalized.endsWith(".")) normalized = normalized.substring(0, normalized.length() - 1);
        for (String domain : BLOCKED_DOMAINS)
            if (normalized.equals(domain) || normalized.endsWith("." + domain)) return true;
        return false;
    }

    public static Decision decide(String raw) {
        if (raw == null || raw.trim().isEmpty() || raw.contains("\\")) return Decision.UNSUPPORTED;
        try {
            URI u = new URI(raw);
            String scheme = u.getScheme();
            String host = host(raw);
            if (blockedHost(host)) return Decision.BLOCKED;
            if (host.isEmpty() || scheme == null) return Decision.UNSUPPORTED;
            // HTTPS only: no implicit external-app intents, file/data URLs, or insecure pages.
            return "https".equalsIgnoreCase(scheme) ? Decision.ALLOW : Decision.UNSUPPORTED;
        } catch (Exception e) { return Decision.UNSUPPORTED; }
    }

    public static String fromInput(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        // Treat explicit schemes and common domain-like text as navigation, not search.
        if (s.matches("(?i)^[a-z][a-z0-9+.-]*:.*")) return s;
        if (!s.contains(" ") && (s.contains(".") || s.startsWith("["))) return "https://" + s;
        try { return "https://www.google.com/search?q=" + URLEncoder.encode(s, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}
