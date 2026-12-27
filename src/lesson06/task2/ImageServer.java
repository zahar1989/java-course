package lesson06.task2;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Многопоточный TCP-сервер приёма изображений.
 *
 * <p>Отдельный поток-«приёмник» ждёт подключения в {@code accept()}.
 * Каждый принятый клиент передаётся в пул потоков, поэтому несколько
 * клиентов могут отправлять файлы одновременно и не ждут друг друга.</p>
 */
public class ImageServer implements AutoCloseable {
    /**
     * Слушатель событий сервера. Вызывается из фоновых потоков сервера,
     * поэтому Swing-интерфейс должен сам переносить обновления в EDT.
     */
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
    private final ExecutorService clientPool;
    private final Set<Socket> activeSockets =
            Collections.newSetFromMap(new ConcurrentHashMap<Socket, Boolean>());

    private volatile ServerSocket serverSocket;
    private volatile boolean running;
    private Thread acceptThread;

    /**
     * @param port    порт для прослушивания; {@code 0} — выбрать свободный порт автоматически
     * @param storage хранилище принятых файлов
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
        this.clientPool = Executors.newCachedThreadPool(new ThreadFactory() {
            private final AtomicInteger counter = new AtomicInteger();

            @Override
            public Thread newThread(Runnable task) {
                Thread thread = new Thread(task, "image-client-" + counter.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            }
        });
    }

    /**
     * Занимает порт и запускает фоновый поток, принимающий подключения.
     * Метод не блокирует вызывающий поток.
     */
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
                // нечего делать
            }
            throw e;
        }
        serverSocket = socket;
        running = true;
        acceptThread = new Thread(this::acceptLoop, "image-server-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void acceptLoop() {
        while (running) {
            final Socket client;
            try {
                client = serverSocket.accept();
            } catch (IOException e) {
                if (running) {
                    listener.onClientError("Ошибка accept(): " + e.getMessage());
                }
                break;
            }
            activeSockets.add(client);
            try {
                clientPool.execute(new ClientHandler(client, storage, listener, activeSockets));
            } catch (RejectedExecutionException e) {
                activeSockets.remove(client);
                closeQuietly(client);
            }
        }
    }

    /**
     * Фактический порт сервера. Если сервер создан с портом {@code 0},
     * после {@link #start()} здесь будет выбранный системой свободный порт.
     */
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

    /**
     * Останавливает сервер: закрывает слушающий сокет, обрывает активные
     * соединения и завершает пул потоков.
     */
    @Override
    public void close() {
        running = false;
        ServerSocket socket = serverSocket;
        if (socket != null) {
            closeQuietly(socket);
        }
        for (Socket client : activeSockets) {
            closeQuietly(client);
        }
        activeSockets.clear();
        clientPool.shutdownNow();
        Thread thread = acceptThread;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void closeQuietly(Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException ignored) {
            // закрываем в фоне, ошибка закрытия не важна
        }
    }
}
