package lesson06.task2;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * Хранилище принятых изображений в папке {@code images}.
 *
 * <p>Пока файл принимается по сети, он лежит во временной подпапке
 * {@code images/.incoming}. Затем содержимое проверяется через ImageIO
 * и только после этого файл атомарно переносится в {@code images} под новым
 * именем с временной меткой. Поэтому в списке сервера никогда не появляются
 * недокачанные или битые файлы.</p>
 *
 * <p>Класс потокобезопасен: метод {@link #save(InputStream, long)} можно
 * вызывать одновременно из нескольких потоков-обработчиков клиентов.</p>
 */
public class ImageStorage {
    private static final DateTimeFormatter NAME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS");

    private final Path imagesDir;
    private final Path incomingDir;
    private final AtomicLong sequence = new AtomicLong();

    /**
     * Создаёт папки {@code images} и {@code images/.incoming}, если их ещё нет,
     * и удаляет временные файлы, оставшиеся от прошлого запуска.
     */
    public ImageStorage(Path imagesDir) throws IOException {
        if (imagesDir == null) {
            throw new IllegalArgumentException("imagesDir == null");
        }
        this.imagesDir = imagesDir.toAbsolutePath().normalize();
        this.incomingDir = this.imagesDir.resolve(".incoming");
        Files.createDirectories(this.imagesDir);
        Files.createDirectories(this.incomingDir);
        cleanIncoming();
    }

    /**
     * Абсолютный путь к папке {@code images}.
     */
    public Path getImagesDir() {
        return imagesDir;
    }

    private void cleanIncoming() throws IOException {
        try (Stream<Path> files = Files.list(incomingDir)) {
            files.filter(Files::isRegularFile).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // не мешает запуску сервера
                }
            });
        }
    }

    /**
     * Принимает ровно {@code size} байт из {@code data}, проверяет, что это
     * изображение, и сохраняет его в папку {@code images} под новым именем
     * вида {@code 2026-12-24_15-30-45-123_1.png}.
     *
     * <p>Исходное имя файла от клиента намеренно не используется для пути:
     * новое имя генерирует сервер. Так клиент не может подменить путь
     * (например, прислать {@code ..\..\evil.exe}) или перезаписать чужой файл.</p>
     *
     * @return путь к сохранённому файлу
     * @throws InvalidImageException если данные не являются изображением
     * @throws java.io.EOFException  если поток закончился раньше, чем пришло {@code size} байт
     */
    public Path save(InputStream data, long size) throws IOException {
        if (size <= 0) {
            throw new InvalidImageException("Файл пуст");
        }
        if (size > Protocol.MAX_IMAGE_SIZE) {
            throw new InvalidImageException("Файл слишком большой: максимум "
                    + ImageSupport.formatSize(Protocol.MAX_IMAGE_SIZE));
        }

        Path temp = Files.createTempFile(incomingDir, "upload-", ".part");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                Protocol.copyExactly(data, out, size);
            }

            String extension = detectImageExtension(temp);
            if (extension == null) {
                throw new InvalidImageException(
                        "Файл не является изображением поддерживаемого формата (PNG, JPG, GIF, BMP)");
            }
            BufferedImage image = readImage(temp);
            if (image == null) {
                throw new InvalidImageException(
                        "Файл не является изображением поддерживаемого формата (PNG, JPG, GIF, BMP)");
            }

            Path target = nextImagePath(extension);
            moveIntoImages(temp, target);
            return target;
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    /**
     * Все файлы папки {@code images} (без подпапки {@code .incoming}),
     * сначала самые новые.
     */
    public List<Path> listImages() throws IOException {
        List<Path> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(imagesDir)) {
            files.filter(Files::isRegularFile).forEach(result::add);
        }
        result.sort(Comparator.comparingLong(ImageStorage::lastModified).reversed()
                .thenComparing((Path path) -> path.getFileName().toString()));
        return Collections.unmodifiableList(result);
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private static BufferedImage readImage(Path file) throws IOException {
        try {
            return ImageIO.read(file.toFile());
        } catch (IOException e) {
            throw new InvalidImageException("Не удалось прочитать изображение: " + e.getMessage(), e);
        }
    }

    /**
     * Определяет формат изображения по содержимому файла (а не по расширению)
     * и возвращает расширение с точкой. Если файл не распознан — {@code null}.
     */
    private static String detectImageExtension(Path file) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(file.toFile())) {
            if (input == null) {
                return null;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return null;
            }
            String format = readers.next().getFormatName().toLowerCase(Locale.ROOT);
            if ("jpeg".equals(format) || "jpg".equals(format)) {
                return ".jpg";
            }
            if ("png".equals(format)) {
                return ".png";
            }
            if ("gif".equals(format)) {
                return ".gif";
            }
            if ("bmp".equals(format)) {
                return ".bmp";
            }
            if ("wbmp".equals(format)) {
                return ".wbmp";
            }
            String safeFormat = format.replaceAll("[^a-z0-9]", "");
            return safeFormat.isEmpty() ? null : "." + safeFormat;
        }
    }

    /**
     * Генерирует уникальное имя: временная метка с миллисекундами плюс
     * порядковый номер, который защищает от совпадения имён у параллельных
     * потоков внутри одной миллисекунды.
     */
    private synchronized Path nextImagePath(String extension) {
        while (true) {
            String baseName = LocalDateTime.now().format(NAME_FORMAT)
                    + "_" + sequence.incrementAndGet();
            Path candidate = imagesDir.resolve(baseName + extension);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
    }

    private static void moveIntoImages(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target);
        }
    }
}
