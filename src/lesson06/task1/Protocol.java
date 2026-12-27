package lesson06.task1;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Протокол обмена между клиентом и сервером.
 *
 * <p>Одно TCP-соединение — одна передача файла:</p>
 * <ol>
 *   <li>клиент пишет заголовок: {@code writeUTF(имя)} + {@code writeLong(размер)};</li>
 *   <li>сервер проверяет заголовок и отвечает статусом {@code READY} или {@code ERROR};</li>
 *   <li>после {@code READY} клиент отправляет ровно {@code размер} байт файла;</li>
 *   <li>сервер сохраняет файл и отвечает {@code OK} (с новым именем) или {@code ERROR}.</li>
 * </ol>
 *
 * <p>Все строки — в формате {@link DataOutputStream#writeUTF(String)} (UTF-8),
 * числа — в сетевом порядке байт (big-endian), как их пишут
 * {@link DataOutputStream} и читает {@link DataInputStream}.</p>
 */
public final class Protocol {
    /** Порт сервера по умолчанию. */
    public static final int DEFAULT_PORT = 8888;

    /** Максимальный размер принимаемого файла — 50 МБ. */
    public static final long MAX_IMAGE_SIZE = 50L * 1024 * 1024;

    /** Размер буфера при копировании байт файла. */
    public static final int BUFFER_SIZE = 64 * 1024;

    /** Сервер готов принимать байты файла. */
    public static final String READY = "READY";

    /** Файл успешно принят и сохранён. */
    public static final String OK = "OK";

    /** Ошибка: файл отклонён или не сохранён. */
    public static final String ERROR = "ERROR";

    private Protocol() {
    }

    /**
     * Записывает заголовок файла и сбрасывает буфер потока.
     */
    public static void writeHeader(DataOutputStream out, String fileName, long fileSize) throws IOException {
        out.writeUTF(fileName);
        out.writeLong(fileSize);
        out.flush();
    }

    /**
     * Читает заголовок файла, отправленный методом {@link #writeHeader}.
     */
    public static FileHeader readHeader(DataInputStream in) throws IOException {
        String fileName = in.readUTF();
        long fileSize = in.readLong();
        return new FileHeader(fileName, fileSize);
    }

    /**
     * Записывает статус ответа и сбрасывает буфер потока.
     *
     * @param status  один из {@link #READY}, {@link #OK}, {@link #ERROR}
     * @param message пояснение: имя сохранённого файла или текст ошибки
     */
    public static void writeStatus(DataOutputStream out, String status, String message) throws IOException {
        out.writeUTF(status);
        out.writeUTF(message);
        out.flush();
    }

    /**
     * Читает статус ответа, отправленный методом {@link #writeStatus}.
     */
    public static StatusMessage readStatus(DataInputStream in) throws IOException {
        String status = in.readUTF();
        String message = in.readUTF();
        return new StatusMessage(status, message);
    }

    /**
     * Копирует ровно {@code size} байт из {@code in} в {@code out}.
     *
     * <p>Читаем именно заданное количество байт, а не «до конца потока»:
     * после файла в том же TCP-соединении идут другие сообщения, и лишние
     * байты нельзя захватывать.</p>
     *
     * @throws EOFException если поток закончился раньше, чем пришло {@code size} байт
     */
    public static void copyExactly(InputStream in, OutputStream out, long size) throws IOException {
        if (size < 0) {
            throw new IllegalArgumentException("Размер не может быть отрицательным: " + size);
        }
        byte[] buffer = new byte[BUFFER_SIZE];
        long remaining = size;
        while (remaining > 0) {
            int toRead = (int) Math.min(buffer.length, remaining);
            int read = in.read(buffer, 0, toRead);
            if (read == -1) {
                throw new EOFException("Поток закончился раньше времени: осталось " + remaining + " байт");
            }
            out.write(buffer, 0, read);
            remaining -= read;
        }
    }
}
