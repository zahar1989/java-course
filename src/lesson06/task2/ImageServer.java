package lesson06.task2;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Многопоточный TCP-сервер приёма изображений.
 *
 * <p>Отдельный поток ждёт подключения в {@code accept()}, а каждый клиент
 * обслуживается своей задачей в пуле потоков — несколько клиентов могут
 * отправлять файлы одновременно.</p>
 */
public class ImageServer implements AutoCloseable {
    /** События сервера; вызываются из фоновых потоков. */
    public interface Listener {
        void onImageSaved(Path file);

        void onClientError(String message);
    }

    private static final Listener NO_OP_LISTENER = new Listener() {
        @Override
        public void onImageSaved(Path file) {
        }

        @Override
        public void onClientError(String message) {
        }
    };

    private final int requestedPort;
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

    /**
     * @param port     порт для прослушивания; {@code 0} — любой свободный порт
     * @param storage  хранилище принятых файлов
     * @param listener слушатель событий; может быть {@code null}
     */
    public ImageServer(int port, ImageStorage storage, Listener listener) {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Некорректный порт: " + port);
        }
        if (storage == null) {
            throw new IllegalArgumentException("storage == null");
        }
        this.requestedPort = port;
        this.storage = storage;
        this.listener = listener != null ? listener : NO_OP_LISTENER;
    }

    /** Занимает порт и запускает фоновый поток приёма подключений. */
    public void start() throws IOException {
        if (running) {
            throw new IllegalStateException("Сервер уже запущен");
        }
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(requestedPort));
        } catch (IOException e) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // нечего закрывать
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
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (IOException e) {
                if (running) {
                    listener.onClientError("Ошибка сервера: " + e.getMessage());
                }
                break;
            }
            try {
                clients.execute(new ClientHandler(socket, storage, listener));
            } catch (RejectedExecutionException e) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // сервер уже останавливается
                }
            }
        }
    }

    /** Фактический порт сервера (удобно при запуске с портом {@code 0}). */
    public int getPort() {
        ServerSocket socket = serverSocket;
        return socket != null ? socket.getLocalPort() : requestedPort;
    }

    public ImageStorage getStorage() {
        return storage;
    }

    public boolean isRunning() {
        return running;
    }

    /** Останавливает сервер: закрывает слушающий сокет и пул потоков. */
    @Override
    public void close() {
        running = false;
        ServerSocket socket = serverSocket;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // уже закрыт
            }
        }
        clients.shutdownNow();
        Thread thread = acceptThread;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
