package com.github.wadahiro.midpoint.tester;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import com.github.wadahiro.midpoint.configtester.provided.InMemoryLdapSystem;

/**
 * The in-memory LDAP server behind a TCP proxy that closes a connection idle for {@code idleMillis}, as a directory
 * server's or a firewall's idle timeout does: a connection that waits for a slow client between two requests.
 */
public class IdleKillingLdapSystem extends InMemoryLdapSystem {

    static volatile long idleMillis = 5000;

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
                    AtomicLong last = new AtomicLong(System.currentTimeMillis());
                    pump(client, server, last, false);
                    pump(server, client, last, true);
                    watch(client, server, last);
                } catch (IOException e) {
                    return;
                }
            }
        }, "idle-killing-proxy");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @Override
    public Map<String, String> configuration() {
        Map<String, String> real = new java.util.HashMap<>(super.configuration());
        real.put("port", String.valueOf(proxy.getLocalPort()));
        return real;
    }

    private static void pump(Socket from, Socket to, AtomicLong last, boolean answers) {
        Thread t = new Thread(() -> {
            byte[] buffer = new byte[8192];
            try (InputStream in = from.getInputStream()) {
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    last.set(System.currentTimeMillis());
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
        }, "idle-killing-proxy-pump");
        t.setDaemon(true);
        t.start();
    }

    private static void watch(Socket client, Socket server, AtomicLong last) {
        Thread t = new Thread(() -> {
            while (!client.isClosed() && !server.isClosed()) {
                if (System.currentTimeMillis() - last.get() > idleMillis) {
                    System.out.println("PROXY closes an idle connection");
                    close(client);
                    close(server);
                    return;
                }
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "idle-killing-proxy-watch");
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
