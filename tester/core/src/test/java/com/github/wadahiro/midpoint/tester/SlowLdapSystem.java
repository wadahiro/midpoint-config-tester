package com.github.wadahiro.midpoint.tester;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;

import com.github.wadahiro.midpoint.configtester.provided.InMemoryLdapSystem;

/** The in-memory LDAP server behind a TCP proxy that can hold back what the server answers. */
public class SlowLdapSystem extends InMemoryLdapSystem {

    /** Holds back what the server answers by this long (an LDAP server slower than the connector's timeout). */
    static volatile long responseDelayMillis = 0;

    private ServerSocket proxy;

    @Override
    public void start(String resourceOid, String resourceName) {
        super.start(resourceOid, resourceName);
        try {
            proxy = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        int upstream = Integer.parseInt(super.configuration().get("port"));
        Thread acceptor = new Thread(() -> {
            while (!proxy.isClosed()) {
                try {
                    Socket client = proxy.accept();
                    Socket server = new Socket(InetAddress.getLoopbackAddress(), upstream);
                    pump(client, server, false);
                    pump(server, client, true);
                } catch (IOException e) {
                    return;
                }
            }
        }, "slow-ldap-proxy");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @Override
    public Map<String, String> configuration() {
        Map<String, String> real = new java.util.HashMap<>(super.configuration());
        real.put("port", String.valueOf(proxy.getLocalPort()));
        return real;
    }

    private static void pump(Socket from, Socket to, boolean answers) {
        Thread t = new Thread(() -> {
            byte[] buffer = new byte[8192];
            try (InputStream in = from.getInputStream()) {
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    if (answers && responseDelayMillis > 0) {
                        Thread.sleep(responseDelayMillis);
                    }
                    to.getOutputStream().write(buffer, 0, n);
                    to.getOutputStream().flush();
                }
            } catch (IOException | InterruptedException e) {
                // closed
            } finally {
                close(from);
                close(to);
            }
        }, "slow-ldap-proxy-pump");
        t.setDaemon(true);
        t.start();
    }

    private static void close(Socket s) {
        try {
            s.close();
        } catch (IOException e) {
            // already closed
        }
    }
}
