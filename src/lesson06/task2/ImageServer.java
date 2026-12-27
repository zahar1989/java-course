package lesson06.task2;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Принимает подключения в отдельном потоке, клиентов обслуживает пул потоков.
public class ImageServer implements AutoCloseable {
    public interface Listener {
        void onImageSaved(Path file);

        void onClientError(String message);
    }

    private final int port;
    private final ImageStorage storage;
    private final Listener listener;
    private final ExecutorService clients = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "image-client");
        thread.setDaemon(true);
        return thread;
    });

    private volatile ServerSocket serverSocket;
    private volatile boolean running;
    private Thread acceptThread;

    public ImageServer(int port, ImageStorage storage, Listener listener) {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Некорректный порт: " + port);
        }
        this.port = port;
        this.storage = storage;
        this.listener = listener;
    }

    public void start() throws IOException {
        if (running) {
            throw new IllegalStateException("Сервер уже запущен");
        }
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port));
        } catch (IOException e) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
        serverSocket = socket;
        running = true;
        acceptThread = new Thread(this::acceptClients, "image-server-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void acceptClients() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                clients.execute(new ClientHandler(socket, storage, listener));
            } catch (IOException e) {
                if (running) {
                    listener.onClientError("Ошибка сервера: " + e.getMessage());
                }
                break;
            }
        }
    }

    public int getPort() {
        ServerSocket socket = serverSocket;
        return socket != null ? socket.getLocalPort() : port;
    }

    @Override
    public void close() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        Thread thread = acceptThread;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        clients.shutdownNow();
    }
}
