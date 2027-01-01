package com.financeengine.interests.internal.graph;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/** Stands between the driver and the server, so that a test can stop or stall the server. */
class CuttableProxy implements AutoCloseable {

    private final URI target;
    private final ServerSocket server;
    private final List<Socket> sockets = new ArrayList<>();
    private volatile boolean cut;
    private volatile boolean stalled;

    CuttableProxy(String uri) throws IOException {
        target = URI.create(uri);
        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(this::accept);
    }

    String uri() {
        return "bolt://127.0.0.1:" + server.getLocalPort();
    }

    synchronized void cut() {
        cut = true;
        sockets.forEach(CuttableProxy::closeQuietly);
        sockets.clear();
    }

    void restore() {
        cut = false;
        stalled = false;
    }

    /** Connections stay open and nothing gets through. */
    void stall() {
        stalled = true;
    }

    private void accept() {
        while (!server.isClosed()) {
            try {
                join(server.accept());
            } catch (IOException e) {
                // Closed, or the server behind is not there.
            }
        }
    }

    private synchronized void join(Socket client) throws IOException {
        if (cut) {
            client.close();
            return;
        }
        Socket onward = new Socket(target.getHost(), target.getPort());
        sockets.add(client);
        sockets.add(onward);
        pipe(client, onward);
        pipe(onward, client);
    }

    private void pipe(Socket from, Socket to) {
        Thread.ofVirtual().start(() -> {
            try (InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                    if (!stalled) {
                        out.write(buffer, 0, read);
                    }
                }
            } catch (IOException e) {
                // Cut.
            }
        });
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException e) {
            // Already gone.
        }
    }

    @Override
    public void close() throws IOException {
        cut();
        server.close();
    }
}
