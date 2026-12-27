package lesson06.task2;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.nio.file.Path;
import lesson06.common.ImageSupport;
import lesson06.common.Protocol;

/**
 * Обслуживает одного клиента в отдельном потоке: читает заголовок,
 * принимает файл через {@link ImageStorage} и отправляет ответ.
 */
final class ClientHandler implements Runnable {
    private static final int READ_TIMEOUT_MS = 60_000;

    private final Socket socket;
    private final ImageStorage storage;
    private final ImageServer.Listener listener;

    ClientHandler(Socket socket, ImageStorage storage, ImageServer.Listener listener) {
        this.socket = socket;
        this.storage = storage;
        this.listener = listener;
    }

    @Override
    public void run() {
        String remote = String.valueOf(socket.getRemoteSocketAddress());
        try (Socket client = socket) {
            client.setSoTimeout(READ_TIMEOUT_MS);
            DataInputStream in = new DataInputStream(new BufferedInputStream(client.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(client.getOutputStream()));

            String fileName;
            long size;
            try {
                fileName = in.readUTF();
                size = in.readLong();
            } catch (IOException e) {
                listener.onClientError("Клиент " + remote + ": не удалось прочитать заголовок ("
                        + e.getMessage() + ")");
                return;
            }

            String error = checkHeader(fileName, size);
            if (error != null) {
                sendStatus(out, Protocol.ERROR, error);
                return;
            }

            // Байты файла принимаем только после проверки заголовка.
            sendStatus(out, Protocol.READY, "Можно передавать файл");

            try {
                Path saved = storage.save(in, size);
                sendStatus(out, Protocol.OK, saved.getFileName().toString());
                listener.onImageSaved(saved);
            } catch (EOFException e) {
                listener.onClientError("Клиент " + remote + " оборвал передачу: файл пришёл не полностью");
                try {
                    sendStatus(out, Protocol.ERROR, "Файл передан не полностью");
                } catch (IOException ignored) {
                    // клиент уже отключился
                }
            } catch (IOException e) {
                String message = e.getMessage() != null ? e.getMessage() : "Не удалось сохранить файл";
                try {
                    sendStatus(out, Protocol.ERROR, message);
                } catch (IOException ignored) {
                    // клиент уже отключился
                }
                listener.onClientError("Клиент " + remote + " (файл " + fileName + "): " + message);
            }
        } catch (IOException e) {
            listener.onClientError("Ошибка при обслуживании клиента " + remote + ": " + e.getMessage());
        }
    }

    private static String checkHeader(String fileName, long size) {
        if (fileName == null || fileName.trim().isEmpty()) {
            return "Не указано имя файла";
        }
        if (size <= 0) {
            return "Файл пуст";
        }
        if (size > Protocol.MAX_IMAGE_SIZE) {
            return "Файл слишком большой: максимум "
                    + ImageSupport.formatSize(Protocol.MAX_IMAGE_SIZE);
        }
        return null;
    }

    private static void sendStatus(DataOutputStream out, String status, String message) throws IOException {
        out.writeUTF(status);
        out.writeUTF(message);
        out.flush();
    }
}
