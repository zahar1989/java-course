package lesson06.task2;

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
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import lesson06.common.ImageSupport;
import lesson06.common.Protocol;

/**
 * Папка {@code images} с принятыми картинками.
 *
 * <p>Файл сначала пишется во временную подпапку {@code images/.incoming},
 * проверяется через ImageIO и только потом переносится в {@code images}
 * под новым именем с временной меткой. Поэтому недокачанные и битые файлы
 * в список сервера не попадают.</p>
 */
public class ImageStorage {
    private static final DateTimeFormatter NAME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS");

    private final Path imagesDir;
    private final Path incomingDir;
    private final AtomicLong sequence = new AtomicLong();

    /** Создаёт {@code images} и {@code images/.incoming}, чистит старые временные файлы. */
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
     * Принимает ровно {@code size} байт, проверяет, что это изображение,
     * и сохраняет его под новым именем вида {@code 2026-12-24_15-30-45-123_1.png}.
     * Имя от клиента в пути не используется — новое имя генерирует сервер.
     *
     * @return путь к сохранённому файлу
     */
    public Path save(InputStream data, long size) throws IOException {
        if (size <= 0) {
            throw new IOException("Файл пуст");
        }
        if (size > Protocol.MAX_IMAGE_SIZE) {
            throw new IOException("Файл слишком большой: максимум "
                    + ImageSupport.formatSize(Protocol.MAX_IMAGE_SIZE));
        }

        Path temp = Files.createTempFile(incomingDir, "upload-", ".part");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                Protocol.copyExactly(data, out, size);
            }

            String extension = imageExtension(temp);
            if (extension == null) {
                throw new IOException("Файл не является изображением поддерживаемого формата (PNG, JPG, GIF, BMP)");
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

    /** Все файлы папки {@code images} (без {@code .incoming}), сначала новые. */
    public List<Path> listImages() throws IOException {
        List<Path> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(imagesDir)) {
            files.filter(Files::isRegularFile).forEach(result::add);
        }
        result.sort(Comparator.comparingLong(ImageStorage::lastModified).reversed()
                .thenComparing(path -> path.getFileName().toString()));
        return result;
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    /**
     * Проверяет, что файл читается как изображение, и возвращает расширение
     * по формату из содержимого (а не по имени от клиента).
     */
    private static String imageExtension(Path file) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(file.toFile())) {
            if (input == null) {
                return null;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                if (reader.read(0) == null) {
                    return null;
                }
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if ("jpeg".equals(format) || "jpg".equals(format)) {
                    return ".jpg";
                }
                if ("png".equals(format) || "gif".equals(format)
                        || "bmp".equals(format) || "wbmp".equals(format)) {
                    return "." + format;
                }
                String safeFormat = format.replaceAll("[^a-z0-9]", "");
                return safeFormat.isEmpty() ? null : "." + safeFormat;
            } catch (IOException | RuntimeException e) {
                throw new IOException("Не удалось прочитать изображение: " + e.getMessage(), e);
            } finally {
                reader.dispose();
            }
        }
    }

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
