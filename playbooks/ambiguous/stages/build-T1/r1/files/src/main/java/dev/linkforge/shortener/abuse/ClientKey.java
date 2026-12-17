package dev.linkforge.shortener.abuse;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.HexFormat;

/** Turns a socket address into the identity that a limit applies to. */
final class ClientKey {

    private ClientKey() {
    }

    /**
     * IPv4 counts per address. IPv6 counts per /64, because one subscriber normally controls a
     * whole /64 and could otherwise use a new address for every request.
     */
    static String of(String remoteAddress) {
        try {
            byte[] address = InetAddress.getByName(remoteAddress).getAddress();
            return address.length == 4
                    ? "v4:" + HexFormat.of().formatHex(address)
                    : "v6:" + HexFormat.of().formatHex(Arrays.copyOf(address, 8));
        } catch (UnknownHostException unparsable) {
            return "unknown";
        }
    }
}
