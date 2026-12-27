package lesson06.task2;

import java.io.IOException;
import java.nio.file.Paths;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import lesson06.common.Protocol;

/**
 * Урок 6, задача 2: сервер приёма картинок.
 *
 * <p>Сервер: окно Swing со списком принятых изображений и их просмотром.
 * Запуск: {@code java -cp out lesson06.task2.Main [порт]}.
 * Порт по умолчанию — 8888, папка для файлов — {@code images} в текущем
 * каталоге (создаётся автоматически).</p>
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        int port = Protocol.DEFAULT_PORT;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                System.err.println("Порт должен быть числом: " + args[0]);
                return;
            }
            if (port < 1 || port > 65535) {
                System.err.println("Порт должен быть от 1 до 65535: " + port);
                return;
            }
        }
        final int serverPort = port;

        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // оставляем стандартный вид Swing
            }
            try {
                ImageStorage storage = new ImageStorage(Paths.get("images"));
                ServerFrame frame = new ServerFrame(storage);
                frame.startServer(serverPort);
                frame.setVisible(true);
            } catch (IOException e) {
                JOptionPane.showMessageDialog(null,
                        "Не удалось запустить сервер на порту " + serverPort + ":\n" + e.getMessage(),
                        "Ошибка запуска", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }
}
