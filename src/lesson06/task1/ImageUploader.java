package lesson06.task1;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import lesson06.common.ImageSupport;
import lesson06.common.Protocol;

/**
 * Отправка одного файла на сервер. Не зависит от Swing, поэтому
 * вызывается из фонового потока.
 */
public final class ImageUploader {
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 60_000;

    private ImageUploader() {
    }

    /**
     * Отправляет файл и возвращает имя, под которым сервер его сохранил.
     * Если сервер отказал или сеть недоступна, бросает IOException.
     */
    public static String upload(String host, int port, Path file) throws IOException {
        if (host == null || host.trim().isEmpty()) {
            throw new IOException("Не указан адрес сервера");
        }
        if (port < 1 || port > 65535) {
            throw new IOException("Некорректный порт: " + port);
        }
        if (file == null || !Files.isRegularFile(file)) {
            throw new IOException("Файл не найден: " + file);
        }
        long size = Files.size(file);
        if (size == 0) {
            throw new IOException("Файл пуст — нечего отправлять");
        }
        if (size > Protocol.MAX_IMAGE_SIZE) {
            throw new IOException("Файл слишком большой: максимум "
                    + ImageSupport.formatSize(Protocol.MAX_IMAGE_SIZE));
        }

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host.trim(), port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);

            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));

            // 1. Заголовок: имя и размер файла.
            out.writeUTF(file.getFileName().toString());
            out.writeLong(size);
            out.flush();

            // 2. Сервер проверяет заголовок и разрешает передачу.
            String status = in.readUTF();
            String message = in.readUTF();
            if (!Protocol.READY.equals(status)) {
                throw new IOException(message);
            }

            // 3. Байты файла — ровно size штук.
            try (InputStream fileIn = new BufferedInputStream(Files.newInputStream(file))) {
                Protocol.copyExactly(fileIn, out, size);
            }
            out.flush();

            // 4. Результат сохранения: новое имя файла или причина отказа.
            status = in.readUTF();
            message = in.readUTF();
            if (!Protocol.OK.equals(status)) {
                throw new IOException(message);
            }
            return message;
        }
    }
}
