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

/**
 * Отправка одного файла на сервер по протоколу {@link Protocol}.
 *
 * <p>Класс не зависит от Swing: его можно вызывать из фонового потока
 * (в окне клиента это делает {@code SwingWorker}) или из тестов.</p>
 */
public final class ImageUploader {
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 60_000;

    private ImageUploader() {
    }

    /**
     * Отправляет файл на сервер и возвращает ответ сервера.
     *
     * @throws IOException при ошибке сети или файла (сервер недоступен,
     *                     соединение оборвалось, файл не читается и т. п.)
     */
    public static UploadResult upload(String host, int port, Path file) throws IOException {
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
            // Ждём ответа сервера (READY / OK / ERROR) не дольше минуты.
            socket.setSoTimeout(READ_TIMEOUT_MS);

            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));

            // 1. Заголовок: имя и размер.
            Protocol.writeHeader(out, file.getFileName().toString(), size);

            // 2. Ждём разрешения от сервера, прежде чем передавать байты.
            StatusMessage ready = Protocol.readStatus(in);
            if (!ready.isReady()) {
                return UploadResult.failure(ready.getMessage());
            }

            // 3. Ровно size байт файла.
            try (InputStream fileIn = new BufferedInputStream(Files.newInputStream(file))) {
                Protocol.copyExactly(fileIn, out, size);
            }
            out.flush();

            // 4. Ответ сервера: OK с новым именем или ERROR с причиной.
            StatusMessage result = Protocol.readStatus(in);
            if (result.isOk()) {
                return UploadResult.success(result.getMessage());
            }
            return UploadResult.failure(result.getMessage());
        }
    }
}
