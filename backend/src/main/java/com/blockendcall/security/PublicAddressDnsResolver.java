package com.blockendcall.security;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/** Resolves webhook hosts once per connection and rejects non-public destinations. */
@Component
public class PublicAddressDnsResolver implements DnsResolver {

    private final SystemDefaultDnsResolver delegate = SystemDefaultDnsResolver.INSTANCE;

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        InetAddress[] addresses = delegate.resolve(host);
        if (addresses.length == 0) {
            throw new UnknownHostException("Webhook host has no addresses");
        }
        for (InetAddress address : addresses) {
            if (isForbiddenAddress(address)) {
                throw new UnknownHostException("Webhook host resolves to a non-public address");
            }
        }
        return addresses;
    }

    @Override
    public String resolveCanonicalHostname(String host) throws UnknownHostException {
        return delegate.resolveCanonicalHostname(host);
    }

    public void validate(String host) {
        try {
            resolve(host);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Webhook URL must resolve only to public addresses");
        }
    }

    private boolean isForbiddenAddress(InetAddress address) {
        if (address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isAnyLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }

        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            int third = bytes[2] & 0xff;
            return first == 0 || first == 10 || first >= 224
                    || (first == 100 && (second & 0xc0) == 0x40)
                    || (first == 172 && second >= 16 && second <= 31)
                    || (first == 192 && (second == 168
                    || (second == 0 && (third == 0 || third == 2))))
                    || (first == 198 && (second == 18 || second == 19
                    || (second == 51 && third == 100)))
                    || (first == 203 && second == 0 && third == 113);
        }
        if (address instanceof Inet6Address) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            int third = bytes[2] & 0xff;
            int fourth = bytes[3] & 0xff;
            boolean globalUnicast = (first & 0xe0) == 0x20;
            boolean documentation = first == 0x20 && second == 0x01
                    && third == 0x0d && fourth == 0xb8;
            boolean transition = first == 0x20 && second == 0x02;
            return !globalUnicast || documentation || transition
                    || (first == 0x20 && second == 0x01 && third == 0x00);
        }
        return true;
    }
}
