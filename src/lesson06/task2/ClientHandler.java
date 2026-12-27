package lesson06.task2;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.nio.file.Path;
import java.util.Set;

/**
 * Обслуживает одного клиента в отдельном потоке: читает заголовок, принимает
 * файл через {@link ImageStorage} и отправляет ответ.
 */
final class ClientHandler implements Runnable {
    private static final int READ_TIMEOUT_MS = 60_000;

    private final Socket socket;
    private final ImageStorage storage;
    private final ImageServer.Listener listener;
    private final Set<Socket> activeSockets;

    ClientHandler(Socket socket, ImageStorage storage, ImageServer.Listener listener,
                  Set<Socket> activeSockets) {
        this.socket = socket;
        this.storage = storage;
        this.listener = listener;
        this.activeSockets = activeSockets;
    }

    @Override
    public void run() {
        String remote = String.valueOf(socket.getRemoteSocketAddress());
        try (Socket client = socket) {
            client.setSoTimeout(READ_TIMEOUT_MS);
            DataInputStream in = new DataInputStream(new BufferedInputStream(client.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(client.getOutputStream()));

            FileHeader header;
            try {
                header = Protocol.readHeader(in);
            } catch (IOException e) {
                // Клиент закрыл соединение или прислал мусор вместо заголовка —
                // отвечать уже некуда (или протокол нарушен).
                listener.onClientError("Клиент " + remote + ": не удалось прочитать заголовок ("
                        + e.getMessage() + ")");
                return;
            }

            String validationError = validateHeader(header);
            if (validationError != null) {
                Protocol.writeStatus(out, Protocol.ERROR, validationError);
                return;
            }

            // Разрешаем передачу байт только после проверки заголовка:
            // клиент не потратит трафик на файл, который сервер всё равно отклонит.
            Protocol.writeStatus(out, Protocol.READY, "Можно передавать файл");

            try {
                Path saved = storage.save(in, header.getFileSize());
                Protocol.writeStatus(out, Protocol.OK, saved.getFileName().toString());
                listener.onImageSaved(saved);
            } catch (InvalidImageException e) {
                Protocol.writeStatus(out, Protocol.ERROR, e.getMessage());
                listener.onClientError("Клиент " + remote + " (файл "
                        + header.getFileName() + "): " + e.getMessage());
            } catch (EOFException e) {
                listener.onClientError("Клиент " + remote + " оборвал передачу: файл пришёл не полностью");
                try {
                    Protocol.writeStatus(out, Protocol.ERROR, "Файл передан не полностью");
                } catch (IOException ignored) {
                    // клиент уже отключился
                }
            }
        } catch (IOException e) {
            listener.onClientError("Ошибка при обслуживании клиента " + remote + ": " + e.getMessage());
        } finally {
            activeSockets.remove(socket);
        }
    }

    private static String validateHeader(FileHeader header) {
        String name = header.getFileName();
        if (name == null || name.trim().isEmpty()) {
            return "Не указано имя файла";
        }
        if (header.getFileSize() <= 0) {
            return "Файл пуст";
        }
        if (header.getFileSize() > Protocol.MAX_IMAGE_SIZE) {
            return "Файл слишком большой: максимум "
                    + ImageSupport.formatSize(Protocol.MAX_IMAGE_SIZE);
        }
        return null;
    }
}
