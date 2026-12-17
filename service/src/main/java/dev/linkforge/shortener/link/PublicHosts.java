package dev.linkforge.shortener.link;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Tells public hosts from internal ones by looking at the name only. There is no DNS lookup:
 * the answer could change between the check and the visit, and the service never fetches
 * targets itself, so a lookup would add latency without adding safety.
 */
final class PublicHosts {

    private static final Pattern DOTTED_QUAD = Pattern.compile(
            "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}");

    /** Browsers read 2130706433, 0x7f.1 and 0177.0.0.1 as IPv4 addresses. */
    private static final Pattern NUMERIC_LABEL = Pattern.compile("\\d+|0x[0-9a-f]*");

    private static final List<String> INTERNAL_SUFFIXES =
            List.of(".localhost", ".local", ".internal", ".intranet", ".lan", ".home.arpa");

    private PublicHosts() {
    }

    static boolean isPublic(String host) {
        String name = host.toLowerCase(Locale.ROOT);
        if (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.startsWith("[") || DOTTED_QUAD.matcher(name).matches()) {
            return isPublicAddress(name);
        }
        String lastLabel = name.substring(name.lastIndexOf('.') + 1);
        if (!name.contains(".") || NUMERIC_LABEL.matcher(lastLabel).matches()) {
            return false;
        }
        return INTERNAL_SUFFIXES.stream().noneMatch(name::endsWith);
    }

    /** Only called with an address literal, which getByName parses without a lookup. */
    private static boolean isPublicAddress(String literal) {
        try {
            InetAddress address = InetAddress.getByName(literal);
            if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                    || address.isSiteLocalAddress() || address.isMulticastAddress()) {
                return false;
            }
            byte[] bytes = address.getAddress();
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            if (address instanceof Inet4Address) {
                boolean carrierGradeNat = first == 100 && second >= 64 && second <= 127;
                return first != 0 && first < 240 && !carrierGradeNat;
            }
            // Global unicast is 2000::/3. Everything else is private, reserved or a mapped IPv4.
            return (first & 0xe0) == 0x20;
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
