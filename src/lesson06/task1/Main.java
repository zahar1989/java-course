package lesson06.task1;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Урок 6, задача 1: отправка картинки.
 *
 * <p>Клиент: окно Swing для выбора картинки, предпросмотра и отправки
 * на сервер (задача 2). Запуск:
 * {@code java -cp out lesson06.task1.Main [хост [порт]]}.
 * По умолчанию — {@code 127.0.0.1:8888}.</p>
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = Protocol.DEFAULT_PORT;
        if (args.length > 1) {
            try {
                port = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                System.err.println("Порт должен быть числом: " + args[1]);
                return;
            }
            if (port < 1 || port > 65535) {
                System.err.println("Порт должен быть в диапазоне 1–65535: " + port);
                return;
            }
        }
        final String defaultHost = host;
        final int defaultPort = port;

        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                } catch (Exception ignored) {
                    // используем стандартный вид Swing
                }
                new ClientFrame(defaultHost, defaultPort).setVisible(true);
            }
        });
    }
}
