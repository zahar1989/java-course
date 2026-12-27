import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import lesson06.task1.FileHeader;
import lesson06.task1.ImageSupport;
import lesson06.task1.ImageUploader;
import lesson06.task1.Protocol;
import lesson06.task1.StatusMessage;
import lesson06.task1.UploadResult;
import lesson06.task2.ImageServer;
import lesson06.task2.ImageStorage;
import lesson06.task2.InvalidImageException;

/**
 * Автономный набор тестов для домашнего задания к уроку 6.
 * Не требует JUnit и других внешних библиотек.
 */
public class Lesson06Tests {
    private static final Pattern NEW_NAME = Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}-\\d{3}_\\d+\\.(png|jpg|gif|bmp|wbmp)");

    private static int passed = 0;
    private static int failed = 0;

    private interface TestBody {
        void run() throws Exception;
    }

    public static void main(String[] args) {
        section("Протокол");
        runProtocolTests();

        section("Вспомогательные методы для изображений");
        runImageSupportTests();

        section("Хранилище изображений (ImageStorage)");
        runStorageTests();

        section("Клиент и сервер по TCP");
        runClientServerTests();

        System.out.println();
        System.out.println("============================================================");
        System.out.println("ИТОГО: пройдено " + passed + ", провалено " + failed);
        if (failed > 0) {
            System.out.println("Есть проваленные тесты.");
            System.exit(1);
        }
        System.out.println("Все тесты успешно пройдены.");
    }

    // ------------------------------------------------------------------
    // Протокол
    // ------------------------------------------------------------------

    private static void runProtocolTests() {
        test("Заголовок: имя в UTF и размер long туда-обратно", () -> {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            Protocol.writeHeader(out, "Картинка с пробелами.png", 123_456_789_012L);

            DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
            FileHeader header = Protocol.readHeader(in);
            checkEquals("Картинка с пробелами.png", header.getFileName(), "имя файла");
            checkEquals(123_456_789_012L, header.getFileSize(), "размер файла");
            checkEquals(0, in.available(), "лишние байты после заголовка");
        });

        test("Статусы READY / OK / ERROR с русским текстом", () -> {
            for (String status : new String[]{Protocol.READY, Protocol.OK, Protocol.ERROR}) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(bytes);
                String message = "Сообщение: " + status + " — проверка";
                Protocol.writeStatus(out, status, message);

                DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
                StatusMessage parsed = Protocol.readStatus(in);
                checkEquals(status, parsed.getStatus(), "статус");
                checkEquals(message, parsed.getMessage(), "сообщение");
                checkEquals(Protocol.READY.equals(status), parsed.isReady(), "isReady");
                checkEquals(Protocol.OK.equals(status), parsed.isOk(), "isOk");
                checkEquals(Protocol.ERROR.equals(status), parsed.isError(), "isError");
            }
            StatusMessage unknown = new StatusMessage("WHAT", "?");
            check(!unknown.isReady() && !unknown.isOk() && !unknown.isError(), "неизвестный статус");
        });

        test("copyExactly копирует ровно указанное число байт и не трогает остаток", () -> {
            byte[] source = "0123456789".getBytes(StandardCharsets.UTF_8);
            ByteArrayInputStream in = new ByteArrayInputStream(source);
            ByteArrayOutputStream out = new ByteArrayOutputStream();

            Protocol.copyExactly(in, out, 4);

            checkEquals("0123", new String(out.toByteArray(), StandardCharsets.UTF_8), "скопированное");
            checkEquals(6, in.available(), "остаток в источнике");
            checkEquals((int) '4', in.read(), "следующий байт после копии");
        });

        test("copyExactly: 0 байт, нехватка данных и отрицательный размер", () -> {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Protocol.copyExactly(new ByteArrayInputStream(new byte[]{1, 2}), out, 0);
            checkEquals(0, out.size(), "ноль байт");

            expectThrows(EOFException.class,
                    () -> Protocol.copyExactly(new ByteArrayInputStream(new byte[10]), new ByteArrayOutputStream(), 11),
                    "поток короче размера");

            expectThrows(IllegalArgumentException.class,
                    () -> Protocol.copyExactly(new ByteArrayInputStream(new byte[10]), new ByteArrayOutputStream(), -1),
                    "отрицательный размер");
        });
    }

    // ------------------------------------------------------------------
    // ImageSupport
    // ------------------------------------------------------------------

    private static void runImageSupportTests() {
        test("formatSize форматирует байты, килобайты и мегабайты", () -> {
            checkEquals("0 Б", ImageSupport.formatSize(0), "0");
            checkEquals("1023 Б", ImageSupport.formatSize(1023), "1023");
            checkEquals("1.0 КБ", ImageSupport.formatSize(1024), "1024");
            checkEquals("1.5 КБ", ImageSupport.formatSize(1536), "1536");
            checkEquals("1.0 МБ", ImageSupport.formatSize(1024L * 1024L), "1 МБ");
            checkEquals("2.5 МБ", ImageSupport.formatSize(2_621_440L), "2.5 МБ");
        });

        test("scaleToFit сохраняет пропорции и не увеличивает маленькие картинки", () -> {
            BufferedImage big = new BufferedImage(800, 400, BufferedImage.TYPE_INT_RGB);
            BufferedImage scaled = ImageSupport.scaleToFit(big, 200, 200);
            checkEquals(200, scaled.getWidth(), "ширина");
            checkEquals(100, scaled.getHeight(), "высота");

            BufferedImage small = new BufferedImage(100, 50, BufferedImage.TYPE_INT_RGB);
            BufferedImage same = ImageSupport.scaleToFit(small, 200, 200);
            checkEquals(100, same.getWidth(), "маленькая ширина");
            checkEquals(50, same.getHeight(), "маленькая высота");

            BufferedImage tall = new BufferedImage(100, 1000, BufferedImage.TYPE_INT_RGB);
            BufferedImage scaledTall = ImageSupport.scaleToFit(tall, 300, 250);
            checkEquals(25, scaledTall.getWidth(), "высокая ширина");
            checkEquals(250, scaledTall.getHeight(), "высокая высота");
        });

        test("scaleToFit сохраняет прозрачность (ARGB)", () -> {
            BufferedImage transparent = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
            transparent.setRGB(0, 0, 0x00FF0000);
            BufferedImage scaled = ImageSupport.scaleToFit(transparent, 20, 20);
            checkEquals(20, scaled.getWidth(), "ширина");
            checkEquals(20, scaled.getHeight(), "высота");
            check(scaled.getColorModel().hasAlpha(), "альфа-канал сохранён");
        });
    }

    // ------------------------------------------------------------------
    // ImageStorage
    // ------------------------------------------------------------------

    private static void runStorageTests() {
        test("Конструктор создаёт images и .incoming и чистит старые временные файлы", () -> {
            Path dir = Files.createTempDirectory("lesson06-storage-");
            try {
                Path incoming = dir.resolve(".incoming");
                Files.createDirectories(incoming);
                Path leftover = incoming.resolve("upload-old.part");
                Files.write(leftover, new byte[]{1, 2, 3});

                ImageStorage storage = new ImageStorage(dir);
                check(Files.isDirectory(storage.getImagesDir()), "папка images создана");
                check(Files.isDirectory(incoming), "папка .incoming создана");
                check(!Files.exists(leftover), "старый временный файл удалён");
                check(storage.listImages().isEmpty(), "список файлов пуст");
            } finally {
                deleteRecursively(dir);
            }
        });

        test("save сохраняет PNG под новым именем с меткой времени", () -> {
            Path dir = Files.createTempDirectory("lesson06-storage-");
            try {
                ImageStorage storage = new ImageStorage(dir);
                byte[] png = createImageBytes("png", 64, 48, 0x3366CC);

                Path saved = storage.save(new ByteArrayInputStream(png), png.length);

                check(Files.isRegularFile(saved), "файл существует");
                checkEquals(storage.getImagesDir(), saved.getParent(), "файл лежит в images");
                String name = saved.getFileName().toString();
                check(NEW_NAME.matcher(name).matches(), "имя с временной меткой: " + name);
                check(name.endsWith(".png"), "расширение .png");
                check(Arrays.equals(png, Files.readAllBytes(saved)), "содержимое не изменилось");
                checkEquals(1, storage.listImages().size(), "файл виден в списке");
                checkEquals(saved, storage.listImages().get(0), "путь в списке");
                check(countFiles(storage.getImagesDir().resolve(".incoming")) == 0, "временных файлов не осталось");
            } finally {
                deleteRecursively(dir);
            }
        });

        test("Формат определяется по содержимому: JPEG, GIF и BMP получают верное расширение", () -> {
            Path dir = Files.createTempDirectory("lesson06-storage-");
            try {
                ImageStorage storage = new ImageStorage(dir);
                byte[] jpg = createImageBytes("jpg", 48, 32, 0xFF0000);
                Path savedJpg = storage.save(new ByteArrayInputStream(jpg), jpg.length);
                check(savedJpg.getFileName().toString().endsWith(".jpg"), "JPEG -> .jpg: " + savedJpg.getFileName());
                check(Arrays.equals(jpg, Files.readAllBytes(savedJpg)), "JPEG сохранён без изменений");

                byte[] gif = createImageBytes("gif", 32, 32, 0x00AA00);
                Path savedGif = storage.save(new ByteArrayInputStream(gif), gif.length);
                check(savedGif.getFileName().toString().endsWith(".gif"), "GIF -> .gif: " + savedGif.getFileName());

                byte[] bmp = createImageBytes("bmp", 32, 24, 0x0000FF);
                Path savedBmp = storage.save(new ByteArrayInputStream(bmp), bmp.length);
                check(savedBmp.getFileName().toString().endsWith(".bmp"), "BMP -> .bmp: " + savedBmp.getFileName());
                checkEquals(3, storage.listImages().size(), "три файла в списке");
            } finally {
                deleteRecursively(dir);
            }
        });

        test("save отклоняет не-изображение и не оставляет мусора", () -> {
            Path dir = Files.createTempDirectory("lesson06-storage-");
            try {
                ImageStorage storage = new ImageStorage(dir);
                byte[] text = "это не картинка, а обычный текст".getBytes(StandardCharsets.UTF_8);

                InvalidImageException error = expectThrows(InvalidImageException.class,
                        () -> storage.save(new ByteArrayInputStream(text), text.length),
                        "текст вместо изображения");
                check(error.getMessage().contains("не является изображением"), "понятное сообщение: " + error.getMessage());
                check(storage.listImages().isEmpty(), "в images ничего нет");
                check(countFiles(storage.getImagesDir().resolve(".incoming")) == 0, "временный файл удалён");
            } finally {
                deleteRecursively(dir);
            }
        });

        test("save: обрыв потока, пустой файл и превышение лимита отклоняются", () -> {
            Path dir = Files.createTempDirectory("lesson06-storage-");
            try {
                ImageStorage storage = new ImageStorage(dir);

                expectThrows(EOFException.class,
                        () -> storage.save(new ByteArrayInputStream(new byte[10]), 100),
                        "поток короче заявленного размера");

                InvalidImageException empty = expectThrows(InvalidImageException.class,
                        () -> storage.save(new ByteArrayInputStream(new byte[0]), 0), "нулевой размер");
                check(empty.getMessage().contains("пуст"), "сообщение о пустом файле: " + empty.getMessage());

                InvalidImageException huge = expectThrows(InvalidImageException.class,
                        () -> storage.save(new ByteArrayInputStream(new byte[0]), Protocol.MAX_IMAGE_SIZE + 1),
                        "слишком большой размер");
                check(huge.getMessage().contains("слишком большой"), "сообщение о лимите: " + huge.getMessage());

                check(storage.listImages().isEmpty(), "в images ничего нет");
                check(countFiles(storage.getImagesDir().resolve(".incoming")) == 0, "временных файлов не осталось");
            } finally {
                deleteRecursively(dir);
            }
        });

        test("Параллельное сохранение из 12 потоков: имена уникальны, файлы целы", () -> {
            Path dir = Files.createTempDirectory("lesson06-storage-");
            ExecutorService pool = Executors.newFixedThreadPool(12);
            try {
                final ImageStorage storage = new ImageStorage(dir);
                final byte[] png = createImageBytes("png", 80, 60, 0x884422);
                final CountDownLatch start = new CountDownLatch(1);
                List<Future<Path>> futures = new ArrayList<>();
                for (int i = 0; i < 12; i++) {
                    futures.add(pool.submit(new Callable<Path>() {
                        @Override
                        public Path call() throws Exception {
                            start.await();
                            return storage.save(new ByteArrayInputStream(png), png.length);
                        }
                    }));
                }
                start.countDown();

                Set<Path> unique = new HashSet<>();
                for (Future<Path> future : futures) {
                    Path saved = future.get(10, TimeUnit.SECONDS);
                    check(Files.isRegularFile(saved), "файл существует: " + saved);
                    check(Arrays.equals(png, Files.readAllBytes(saved)), "содержимое файла: " + saved);
                    unique.add(saved.getFileName());
                }
                checkEquals(12, unique.size(), "уникальных имён");
                checkEquals(12, storage.listImages().size(), "файлов в images");
                check(countFiles(storage.getImagesDir().resolve(".incoming")) == 0, "временных файлов не осталось");
            } finally {
                pool.shutdownNow();
                deleteRecursively(dir);
            }
        });

        test("listImages показывает все файлы папки images, но не служебную .incoming", () -> {
            Path dir = Files.createTempDirectory("lesson06-storage-");
            try {
                ImageStorage storage = new ImageStorage(dir);
                Files.write(dir.resolve("заметка.txt"), "hello".getBytes(StandardCharsets.UTF_8));
                Path nested = dir.resolve(".incoming").resolve("temp.part");
                Files.write(nested, new byte[]{1});

                List<Path> images = storage.listImages();
                checkEquals(1, images.size(), "только файл из корня images");
                checkEquals("заметка.txt", images.get(0).getFileName().toString(), "имя файла");
            } finally {
                deleteRecursively(dir);
            }
        });
    }

    // ------------------------------------------------------------------
    // Клиент и сервер по TCP
    // ------------------------------------------------------------------

    private static void runClientServerTests() {
        test("Успешная отправка: клиент получает имя сохранённого файла, сервер — байты", () -> {
            Path dir = Files.createTempDirectory("lesson06-server-");
            RecordingListener listener = new RecordingListener();
            ImageServer server = null;
            try {
                server = startServer(dir.resolve("images"), listener);
                Path clientDir = Files.createTempDirectory("lesson06-client-");
                try {
                    byte[] png = createImageBytes("png", 120, 90, 0x2288AA);
                    Path file = clientDir.resolve("Моя картинка.png");
                    Files.write(file, png);

                    UploadResult result = ImageUploader.upload("127.0.0.1", server.getPort(), file);

                    check(result.isSuccess(), "отправка успешна: " + result.getMessage());
                    Path saved = server.getStorage().getImagesDir().resolve(result.getMessage());
                    check(Files.isRegularFile(saved), "файл сохранён: " + saved);
                    check(NEW_NAME.matcher(result.getMessage()).matches(), "новое имя: " + result.getMessage());
                    check(Arrays.equals(png, Files.readAllBytes(saved)), "байты совпадают");

                    Path event = listener.saved.poll(3, TimeUnit.SECONDS);
                    checkEquals(saved, event, "событие onImageSaved");
                    check(listener.errors.isEmpty(), "ошибок нет: " + listener.errors);
                    checkEquals(1, server.getStorage().listImages().size(), "файл в списке сервера");
                } finally {
                    deleteRecursively(clientDir);
                }
            } finally {
                if (server != null) {
                    server.close();
                }
                deleteRecursively(dir);
            }
        });

        test("Сервер отклоняет файл, который не является изображением", () -> {
            Path dir = Files.createTempDirectory("lesson06-server-");
            RecordingListener listener = new RecordingListener();
            ImageServer server = null;
            try {
                server = startServer(dir.resolve("images"), listener);
                Path clientDir = Files.createTempDirectory("lesson06-client-");
                try {
                    Path fake = clientDir.resolve("fake.png");
                    Files.write(fake, "не картинка".getBytes(StandardCharsets.UTF_8));

                    UploadResult result = ImageUploader.upload("127.0.0.1", server.getPort(), fake);

                    check(!result.isSuccess(), "должна быть ошибка");
                    check(result.getMessage().contains("не является изображением"),
                            "текст ошибки: " + result.getMessage());
                    check(server.getStorage().listImages().isEmpty(), "в images ничего нет");
                    String error = listener.errors.poll(3, TimeUnit.SECONDS);
                    check(error != null && error.contains("fake.png"), "ошибка передана слушателю: " + error);
                } finally {
                    deleteRecursively(clientDir);
                }
            } finally {
                if (server != null) {
                    server.close();
                }
                deleteRecursively(dir);
            }
        });

        test("Клиент проверяет файл, адрес и порт до подключения", () -> {
            Path dir = Files.createTempDirectory("lesson06-client-");
            try {
                Path empty = dir.resolve("empty.png");
                Files.write(empty, new byte[0]);
                IOException emptyError = expectThrows(IOException.class,
                        () -> ImageUploader.upload("127.0.0.1", 8888, empty), "пустой файл");
                check(emptyError.getMessage().contains("пуст"), "текст: " + emptyError.getMessage());

                IOException missingError = expectThrows(IOException.class,
                        () -> ImageUploader.upload("127.0.0.1", 8888, dir.resolve("нет-файла.png")), "нет файла");
                check(missingError.getMessage().contains("не найден"), "текст: " + missingError.getMessage());

                Path good = dir.resolve("good.png");
                Files.write(good, createImageBytes("png", 10, 10, 0x123456));

                IOException hostError = expectThrows(IOException.class,
                        () -> ImageUploader.upload("   ", 8888, good), "пустой хост");
                check(hostError.getMessage().contains("адрес"), "текст: " + hostError.getMessage());

                IOException portError = expectThrows(IOException.class,
                        () -> ImageUploader.upload("127.0.0.1", 0, good), "некорректный порт");
                check(portError.getMessage().contains("порт"), "текст: " + portError.getMessage());

                Path huge = dir.resolve("huge.png");
                try (RandomAccessFile raf = new RandomAccessFile(huge.toFile(), "rw")) {
                    raf.setLength(Protocol.MAX_IMAGE_SIZE + 1);
                }
                IOException hugeError = expectThrows(IOException.class,
                        () -> ImageUploader.upload("127.0.0.1", 8888, huge), "слишком большой файл");
                check(hugeError.getMessage().contains("слишком большой"), "текст: " + hugeError.getMessage());
            } finally {
                deleteRecursively(dir);
            }
        });

        test("Сервер отклоняет слишком большой файл, пустое имя и нулевой размер ещё до передачи байт", () -> {
            Path dir = Files.createTempDirectory("lesson06-server-");
            ImageServer server = null;
            try {
                server = startServer(dir.resolve("images"), new RecordingListener());
                int port = server.getPort();

                StatusMessage tooBig = sendRawHeader(port, "big.png", Protocol.MAX_IMAGE_SIZE + 1);
                check(tooBig.isError(), "ожидалась ошибка для большого файла: " + tooBig);
                check(tooBig.getMessage().contains("слишком большой"), "текст: " + tooBig.getMessage());

                StatusMessage noName = sendRawHeader(port, "   ", 100);
                check(noName.isError(), "ожидалась ошибка для пустого имени: " + noName);
                check(noName.getMessage().contains("имя"), "текст: " + noName.getMessage());

                StatusMessage zero = sendRawHeader(port, "zero.png", 0);
                check(zero.isError(), "ожидалась ошибка для нулевого размера: " + zero);
                check(zero.getMessage().contains("пуст"), "текст: " + zero.getMessage());

                check(server.getStorage().listImages().isEmpty(), "файлы не сохранены");
                check(server.isRunning(), "сервер продолжает работать");
            } finally {
                if (server != null) {
                    server.close();
                }
                deleteRecursively(dir);
            }
        });

        test("Обрыв соединения посреди файла не ломает сервер и не оставляет битых файлов", () -> {
            Path dir = Files.createTempDirectory("lesson06-server-");
            RecordingListener listener = new RecordingListener();
            ImageServer server = null;
            Path clientDir = Files.createTempDirectory("lesson06-client-");
            try {
                server = startServer(dir.resolve("images"), listener);
                byte[] png = createImageBytes("png", 200, 150, 0xAA5533);

                try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
                    socket.setSoTimeout(3000);
                    DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                    DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                    Protocol.writeHeader(out, "half.png", png.length);
                    StatusMessage ready = Protocol.readStatus(in);
                    check(ready.isReady(), "сервер готов принимать: " + ready);
                    out.write(png, 0, png.length / 2);
                    out.flush();
                    // закрываем соединение, не дослав вторую половину
                }

                String error = listener.errors.poll(3, TimeUnit.SECONDS);
                check(error != null, "сервер сообщил об обрыве");
                check(server.getStorage().listImages().isEmpty(), "битый файл не попал в images");
                check(countFiles(server.getStorage().getImagesDir().resolve(".incoming")) == 0,
                        "временный файл удалён");

                // Сервер по-прежнему обслуживает клиентов.
                Path good = clientDir.resolve("after.png");
                Files.write(good, png);
                UploadResult result = ImageUploader.upload("127.0.0.1", server.getPort(), good);
                check(result.isSuccess(), "следующая отправка успешна: " + result.getMessage());
            } finally {
                if (server != null) {
                    server.close();
                }
                deleteRecursively(clientDir);
                deleteRecursively(dir);
            }
        });

        test("Путь из имени файла игнорируется: сервер сам выбирает имя в папке images", () -> {
            Path dir = Files.createTempDirectory("lesson06-server-");
            ImageServer server = null;
            try {
                server = startServer(dir.resolve("images"), new RecordingListener());
                byte[] png = createImageBytes("png", 40, 40, 0x00AA88);

                try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
                    socket.setSoTimeout(3000);
                    DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                    DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));

                    Protocol.writeHeader(out, "..\\..\\evil.png", png.length);
                    check(Protocol.readStatus(in).isReady(), "заголовок принят");
                    out.write(png);
                    out.flush();
                    StatusMessage result = Protocol.readStatus(in);
                    check(result.isOk(), "файл сохранён: " + result);
                    check(NEW_NAME.matcher(result.getMessage()).matches(), "новое безопасное имя: " + result.getMessage());

                    Path saved = server.getStorage().getImagesDir().resolve(result.getMessage());
                    check(Files.isRegularFile(saved), "файл лежит в images");
                    check(!Files.exists(dir.resolve("evil.png")), "файл не создан за пределами images");
                    check(!Files.exists(dir.resolve("images").getParent().resolve("evil.png")),
                            "файл не создан рядом с images");
                }
            } finally {
                if (server != null) {
                    server.close();
                }
                deleteRecursively(dir);
            }
        });

        test("Несколько клиентов одновременно: каждый обрабатывается в своём потоке", () -> {
            Path dir = Files.createTempDirectory("lesson06-server-");
            RecordingListener listener = new RecordingListener();
            ImageServer server = null;
            ExecutorService clients = Executors.newFixedThreadPool(8);
            Path clientDir = Files.createTempDirectory("lesson06-client-");
            try {
                server = startServer(dir.resolve("images"), listener);
                final int count = 8;
                final Path[] files = new Path[count];
                final byte[][] contents = new byte[count][];
                for (int i = 0; i < count; i++) {
                    contents[i] = createNoiseImageBytes(420, 320, 1000L + i);
                    files[i] = clientDir.resolve("photo-" + i + ".png");
                    Files.write(files[i], contents[i]);
                }

                final int port = server.getPort();
                final CountDownLatch start = new CountDownLatch(1);
                List<Future<UploadResult>> futures = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    final Path file = files[i];
                    futures.add(clients.submit(new Callable<UploadResult>() {
                        @Override
                        public UploadResult call() throws Exception {
                            start.await();
                            return ImageUploader.upload("127.0.0.1", port, file);
                        }
                    }));
                }
                start.countDown();

                Set<String> savedNames = new HashSet<>();
                for (int i = 0; i < count; i++) {
                    UploadResult result = futures.get(i).get(30, TimeUnit.SECONDS);
                    check(result.isSuccess(), "клиент " + i + ": " + result.getMessage());
                    String name = result.getMessage();
                    check(NEW_NAME.matcher(name).matches(), "новое имя клиента " + i + ": " + name);
                    savedNames.add(name);
                    Path saved = server.getStorage().getImagesDir().resolve(name);
                    check(Arrays.equals(contents[i], Files.readAllBytes(saved)), "содержимое клиента " + i);
                }
                checkEquals(count, savedNames.size(), "все имена уникальны");
                checkEquals(count, server.getStorage().listImages().size(), "все файлы в images");
                waitForQueueSize(listener.saved, count);
                check(listener.errors.isEmpty(), "ошибок нет: " + listener.errors);
            } finally {
                clients.shutdownNow();
                if (server != null) {
                    server.close();
                }
                deleteRecursively(clientDir);
                deleteRecursively(dir);
            }
        });

        test("После close() сервер не принимает подключения", () -> {
            Path dir = Files.createTempDirectory("lesson06-server-");
            ImageServer server = null;
            Path clientDir = Files.createTempDirectory("lesson06-client-");
            try {
                server = startServer(dir.resolve("images"), new RecordingListener());
                int port = server.getPort();
                Path file = clientDir.resolve("pic.png");
                Files.write(file, createImageBytes("png", 20, 20, 0x777777));

                server.close();
                check(!server.isRunning(), "сервер остановлен");

                expectThrows(IOException.class,
                        () -> ImageUploader.upload("127.0.0.1", port, file),
                        "подключение к остановленному серверу");
                server = null;
            } finally {
                if (server != null) {
                    server.close();
                }
                deleteRecursively(clientDir);
                deleteRecursively(dir);
            }
        });
    }

    // ------------------------------------------------------------------
    // Вспомогательные методы
    // ------------------------------------------------------------------

    private static ImageServer startServer(Path imagesDir, ImageServer.Listener listener) throws IOException {
        ImageStorage storage = new ImageStorage(imagesDir);
        ImageServer server = new ImageServer(0, storage, listener);
        server.start();
        return server;
    }

    private static StatusMessage sendRawHeader(int port, String fileName, long size) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(3000);
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            Protocol.writeHeader(out, fileName, size);
            return Protocol.readStatus(in);
        }
    }

    private static final class RecordingListener implements ImageServer.Listener {
        final BlockingQueue<Path> saved = new LinkedBlockingQueue<>();
        final BlockingQueue<String> errors = new LinkedBlockingQueue<>();

        @Override
        public void onImageSaved(Path file) {
            saved.add(file);
        }

        @Override
        public void onClientError(String message) {
            errors.add(message);
        }
    }

    private static byte[] createImageBytes(String format, int width, int height, int rgb) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(rgb));
            g.fillRect(0, 0, width, height);
            g.setColor(Color.WHITE);
            g.fillOval(width / 4, height / 4, Math.max(1, width / 2), Math.max(1, height / 2));
        } finally {
            g.dispose();
        }
        return encode(image, format);
    }

    private static byte[] createNoiseImageBytes(int width, int height, long seed) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(seed);
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = random.nextInt(0x1000000);
        }
        image.setRGB(0, 0, width, height, pixels, 0, width);
        return encode(image, "png");
    }

    private static byte[] encode(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        check(ImageIO.write(image, format, out), "нет ImageIO-писателя для формата " + format);
        return out.toByteArray();
    }

    private static long countFiles(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(Files::isRegularFile).count();
        }
    }

    private static void waitForQueueSize(BlockingQueue<?> queue, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (queue.size() < expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        check(queue.size() >= expected, "не дождались событий: " + queue.size() + " из " + expected);
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // временная папка, повторная попытка не критична
                }
            });
        } catch (IOException ignored) {
            // не мешает результату теста
        }
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("=== " + title + " ===");
    }

    private static void test(String name, TestBody body) {
        try {
            body.run();
            passed++;
            System.out.println("  [OK]   " + name);
        } catch (Throwable error) {
            failed++;
            System.out.println("  [FAIL] " + name + " — " + error);
            error.printStackTrace(System.out);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void checkEquals(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(message + ": ожидалось <" + expected + ">, получено <" + actual + ">");
        }
    }

    private static <T extends Throwable> T expectThrows(Class<T> type, TestBody body, String message) {
        try {
            body.run();
        } catch (Throwable error) {
            if (type.isInstance(error)) {
                return type.cast(error);
            }
            throw new AssertionError(message + ": ожидалось " + type.getSimpleName()
                    + ", получено " + error, error);
        }
        throw new AssertionError(message + ": ожидалось исключение " + type.getSimpleName()
                + ", но его не было");
    }
}
