package lesson06.common;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Константы протокола и копирование файла.
 * Одно соединение — одна картинка:
 * заголовок (имя, размер) -> READY/ERROR -> байты файла -> OK/ERROR.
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
