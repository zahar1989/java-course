package lesson06.common;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Общие настройки и передача байт для протокола клиента и сервера.
 *
 * <p>Одно TCP-соединение — одна картинка:</p>
 * <ol>
 *   <li>клиент отправляет имя и размер файла;</li>
 *   <li>сервер отвечает READY (можно передавать) или ERROR (причина);</li>
 *   <li>клиент передаёт ровно size байт;</li>
 *   <li>сервер отвечает OK (новое имя файла) или ERROR (причина).</li>
 * </ol>
 */
public final class Protocol {
    public static final int DEFAULT_PORT = 8888;
    public static final long MAX_IMAGE_SIZE = 50L * 1024 * 1024;
    public static final int BUFFER_SIZE = 64 * 1024;

    public static final String READY = "READY";
    public static final String OK = "OK";
    public static final String ERROR = "ERROR";

    private Protocol() {
    }

    /**
     * Копирует ровно {@code size} байт из {@code in} в {@code out}.
     * После файла в соединении может идти другое сообщение, поэтому
     * читать «до конца потока» нельзя.
     */
    public static void copyExactly(InputStream in, OutputStream out, long size) throws IOException {
        if (size < 0) {
            throw new IllegalArgumentException("Отрицательный размер: " + size);
        }
        byte[] buffer = new byte[BUFFER_SIZE];
        long left = size;
        while (left > 0) {
            int read = in.read(buffer, 0, (int) Math.min(buffer.length, left));
            if (read == -1) {
                throw new EOFException("Файл пришёл не полностью");
            }
            out.write(buffer, 0, read);
            left -= read;
        }
    }
}
