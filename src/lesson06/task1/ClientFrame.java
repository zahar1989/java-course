package lesson06.task1;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import lesson06.common.ImageSupport;

/**
 * Окно клиента: выбор картинки, предпросмотр и отправка на сервер.
 * Чтение файла и сеть выполняются в фоновых потоках, интерфейс не подвисает.
 */
public class ClientFrame extends JFrame {
    private static final int PREVIEW_WIDTH = 480;
    private static final int PREVIEW_HEIGHT = 340;
    private static final Color STATUS_NORMAL = new Color(0x33, 0x33, 0x33);
    private static final Color STATUS_SUCCESS = new Color(0x1B, 0x6E, 0x2E);
    private static final Color STATUS_ERROR = new Color(0xB0, 0x1C, 0x1C);

    private final JTextField hostField;
    private final JTextField portField;
    private final JButton chooseButton = new JButton("Выбрать файл");
    private final JButton sendButton = new JButton("Отправить");
    private final JLabel previewLabel = new JLabel("Изображение не выбрано", SwingConstants.CENTER);
    private final JLabel fileInfoLabel = new JLabel("Файл не выбран");
    private final JLabel statusLabel = new JLabel("Готов к работе");
    private final JProgressBar progressBar = new JProgressBar();

    private Path selectedFile;
    private File lastDirectory;
    private int previewRequest;
    private boolean sending;

    public ClientFrame(String defaultHost, int defaultPort) {
        super("Отправка изображения на сервер");
        setDefaultCloseOperation(EXIT_ON_CLOSE);

        hostField = new JTextField(defaultHost, 15);
        portField = new JTextField(String.valueOf(defaultPort), 5);
        hostField.setToolTipText("Адрес сервера, например 127.0.0.1");
        portField.setToolTipText("Порт сервера, например 8888");

        lastDirectory = new File(System.getProperty("user.home", "."));
        setLayout(new BorderLayout());

        JPanel connectionPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        connectionPanel.setBorder(BorderFactory.createEmptyBorder(8, 12, 0, 12));
        connectionPanel.add(new JLabel("Сервер:"));
        connectionPanel.add(hostField);
        connectionPanel.add(new JLabel("Порт:"));
        connectionPanel.add(portField);
        add(connectionPanel, BorderLayout.NORTH);

        previewLabel.setOpaque(true);
        previewLabel.setBackground(Color.WHITE);
        previewLabel.setForeground(new Color(0x77, 0x77, 0x77));
        previewLabel.setPreferredSize(new Dimension(PREVIEW_WIDTH, PREVIEW_HEIGHT));
        previewLabel.setBorder(BorderFactory.createLineBorder(new Color(0xC0, 0xC0, 0xC0)));

        JPanel previewPanel = new JPanel(new BorderLayout());
        previewPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(4, 12, 4, 12),
                BorderFactory.createTitledBorder("Предпросмотр")));
        previewPanel.add(previewLabel, BorderLayout.CENTER);
        add(previewPanel, BorderLayout.CENTER);

        fileInfoLabel.setFont(fileInfoLabel.getFont().deriveFont(Font.PLAIN, 13f));
        fileInfoLabel.setAlignmentX(CENTER_ALIGNMENT);

        chooseButton.setToolTipText("Выбрать изображение на диске");
        sendButton.setToolTipText("Передать выбранный файл на сервер");
        sendButton.setEnabled(false);

        JPanel buttonsPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        buttonsPanel.setAlignmentX(CENTER_ALIGNMENT);
        buttonsPanel.add(chooseButton);
        buttonsPanel.add(sendButton);

        progressBar.setIndeterminate(true);
        progressBar.setVisible(false);
        progressBar.setPreferredSize(new Dimension(260, 8));
        progressBar.setMaximumSize(new Dimension(260, 8));
        progressBar.setAlignmentX(CENTER_ALIGNMENT);

        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.PLAIN, 13f));
        statusLabel.setAlignmentX(CENTER_ALIGNMENT);
        statusLabel.setForeground(STATUS_NORMAL);

        JPanel bottomPanel = new JPanel();
        bottomPanel.setLayout(new BoxLayout(bottomPanel, BoxLayout.Y_AXIS));
        bottomPanel.setBorder(BorderFactory.createEmptyBorder(6, 12, 10, 12));
        bottomPanel.add(fileInfoLabel);
        bottomPanel.add(Box.createVerticalStrut(8));
        bottomPanel.add(buttonsPanel);
        bottomPanel.add(Box.createVerticalStrut(6));
        bottomPanel.add(progressBar);
        bottomPanel.add(Box.createVerticalStrut(4));
        bottomPanel.add(statusLabel);
        add(bottomPanel, BorderLayout.SOUTH);

        chooseButton.addActionListener(e -> chooseFile());
        sendButton.addActionListener(e -> sendFile());

        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(null);
    }

    private void chooseFile() {
        JFileChooser chooser = new JFileChooser(lastDirectory);
        chooser.setDialogTitle("Выберите изображение");
        chooser.setMultiSelectionEnabled(false);
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter(
                "Изображения (*.png, *.jpg, *.jpeg, *.gif, *.bmp)", "png", "jpg", "jpeg", "gif", "bmp"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        if (file == null) {
            return;
        }
        File parent = file.getParentFile();
        if (parent != null) {
            lastDirectory = parent;
        }
        loadPreview(file.toPath());
    }

    /**
     * Читает и уменьшает картинку в фоновом потоке, а результат показывает
     * в EDT. Если пользователь успел выбрать другой файл, старый результат
     * игнорируется.
     */
    private void loadPreview(Path path) {
        final int request = ++previewRequest;
        selectedFile = null;
        sendButton.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        fileInfoLabel.setText("Загрузка предпросмотра…");
        setStatus("Открываю «" + path.getFileName() + "»…", STATUS_NORMAL);

        new SwingWorker<Preview, Void>() {
            @Override
            protected Preview doInBackground() throws Exception {
                BufferedImage image = ImageIO.read(path.toFile());
                if (image == null) {
                    throw new IOException("Файл не является изображением поддерживаемого формата (PNG, JPG, GIF, BMP)");
                }
                long size = Files.size(path);
                BufferedImage preview = ImageSupport.scaleToFit(image, PREVIEW_WIDTH - 20, PREVIEW_HEIGHT - 20);
                return new Preview(preview, image.getWidth(), image.getHeight(), size);
            }

            @Override
            protected void done() {
                if (request != previewRequest) {
                    return;
                }
                setCursor(Cursor.getDefaultCursor());
                try {
                    Preview preview = get();
                    selectedFile = path;
                    previewLabel.setIcon(new ImageIcon(preview.image));
                    previewLabel.setText(null);
                    fileInfoLabel.setText(path.getFileName() + " · " + preview.width + "×" + preview.height
                            + " · " + ImageSupport.formatSize(preview.size));
                    fileInfoLabel.setToolTipText(path.toAbsolutePath().toString());
                    sendButton.setEnabled(!sending);
                    setStatus("Файл выбран. Можно отправлять.", STATUS_SUCCESS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    String reason = cause.getMessage() != null ? cause.getMessage() : cause.toString();
                    showPreviewError(path, reason);
                }
            }
        }.execute();
    }

    private void showPreviewError(Path path, String reason) {
        selectedFile = null;
        previewLabel.setIcon(null);
        previewLabel.setText("Не удалось открыть изображение");
        fileInfoLabel.setText("Файл не выбран");
        fileInfoLabel.setToolTipText(null);
        sendButton.setEnabled(false);
        setStatus(reason, STATUS_ERROR);
        JOptionPane.showMessageDialog(this,
                "Не удалось открыть «" + path.getFileName() + "»:\n" + reason,
                "Ошибка", JOptionPane.ERROR_MESSAGE);
    }

    private void sendFile() {
        final Path file = selectedFile;
        if (file == null) {
            JOptionPane.showMessageDialog(this, "Сначала выберите файл изображения.",
                    "Файл не выбран", JOptionPane.WARNING_MESSAGE);
            return;
        }
        final String host = hostField.getText().trim();
        if (host.isEmpty()) {
            showInputError("Укажите адрес сервера.", hostField);
            return;
        }
        final int port = parsePort();
        if (port < 0) {
            showInputError("Порт должен быть числом от 1 до 65535.", portField);
            return;
        }
        if (!Files.isRegularFile(file)) {
            showPreviewError(file, "Файл больше не существует на диске");
            return;
        }

        setBusy(true);
        setStatus("Отправка «" + file.getFileName() + "» на " + host + ":" + port + "…", STATUS_NORMAL);

        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return ImageUploader.upload(host, port, file);
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    String savedName = get();
                    setStatus("Файл отправлен. Сервер сохранил его как " + savedName, STATUS_SUCCESS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    setStatus("Отправка прервана.", STATUS_ERROR);
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    String message = describeError(cause, host, port);
                    setStatus("Не удалось отправить файл: " + message, STATUS_ERROR);
                    JOptionPane.showMessageDialog(ClientFrame.this,
                            "Не удалось отправить файл:\n" + message,
                            "Ошибка отправки", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void setBusy(boolean busy) {
        sending = busy;
        chooseButton.setEnabled(!busy);
        hostField.setEnabled(!busy);
        portField.setEnabled(!busy);
        sendButton.setEnabled(!busy && selectedFile != null);
        progressBar.setVisible(busy);
        setCursor(Cursor.getPredefinedCursor(busy ? Cursor.WAIT_CURSOR : Cursor.DEFAULT_CURSOR));
    }

    private int parsePort() {
        try {
            int port = Integer.parseInt(portField.getText().trim());
            if (port >= 1 && port <= 65535) {
                return port;
            }
        } catch (NumberFormatException ignored) {
            // вернём -1 ниже
        }
        return -1;
    }

    private void showInputError(String message, JTextField field) {
        setStatus(message, STATUS_ERROR);
        JOptionPane.showMessageDialog(this, message, "Проверьте параметры", JOptionPane.WARNING_MESSAGE);
        field.requestFocusInWindow();
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private static String describeError(Throwable cause, String host, int port) {
        if (cause instanceof ConnectException) {
            return "не удалось подключиться к " + host + ":" + port + " — сервер недоступен";
        }
        if (cause instanceof SocketTimeoutException) {
            return "сервер " + host + ":" + port + " не отвечает";
        }
        if (cause instanceof UnknownHostException) {
            return "не найден сервер " + host;
        }
        String message = cause.getMessage();
        return message != null && !message.trim().isEmpty() ? message : cause.toString();
    }

    /** Результат чтения и подготовки предпросмотра. */
    private static final class Preview {
        final BufferedImage image;
        final int width;
        final int height;
        final long size;

        Preview(BufferedImage image, int width, int height, long size) {
            this.image = image;
            this.width = width;
            this.height = height;
            this.size = size;
        }
    }
}
