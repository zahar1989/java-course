package lesson06.task1;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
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

/**
 * Окно клиента: выбор картинки, предпросмотр и отправка на сервер.
 *
 * <p>Сеть работает в фоновом потоке ({@link SwingWorker}), поэтому во время
 * отправки интерфейс не зависает. Все обращения к компонентам Swing
 * выполняются в потоке диспетчеризации событий (EDT).</p>
 */
public class ClientFrame extends JFrame {
    private static final long serialVersionUID = 1L;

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

    public ClientFrame(String defaultHost, int defaultPort) {
        super("Отправка изображения на сервер");
        setDefaultCloseOperation(EXIT_ON_CLOSE);

        hostField = new JTextField(defaultHost, 15);
        portField = new JTextField(String.valueOf(defaultPort), 5);
        hostField.setToolTipText("Адрес сервера, например 127.0.0.1");
        portField.setToolTipText("Порт сервера, например 8888");

        String home = System.getProperty("user.home", ".");
        lastDirectory = new File(home);

        setLayout(new BorderLayout());

        // Верхняя строка: адрес и порт сервера.
        JPanel connectionPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        connectionPanel.setBorder(BorderFactory.createEmptyBorder(8, 12, 0, 12));
        connectionPanel.add(new JLabel("Сервер:"));
        connectionPanel.add(hostField);
        connectionPanel.add(new JLabel("Порт:"));
        connectionPanel.add(portField);
        add(connectionPanel, BorderLayout.NORTH);

        // Центр: предпросмотр выбранной картинки.
        previewLabel.setOpaque(true);
        previewLabel.setBackground(Color.WHITE);
        previewLabel.setForeground(new Color(0x77, 0x77, 0x77));
        previewLabel.setPreferredSize(new Dimension(PREVIEW_WIDTH, PREVIEW_HEIGHT));
        previewLabel.setBorder(BorderFactory.createLineBorder(new Color(0xC0, 0xC0, 0xC0)));

        JPanel previewWrapper = new JPanel(new BorderLayout());
        previewWrapper.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(4, 12, 4, 12),
                BorderFactory.createTitledBorder("Предпросмотр")));
        previewWrapper.add(previewLabel, BorderLayout.CENTER);
        add(previewWrapper, BorderLayout.CENTER);

        // Низ: информация о файле, кнопки, прогресс и статус.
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

        chooseButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                chooseFile();
            }
        });
        sendButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendFile();
            }
        });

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

    private void loadPreview(Path path) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            BufferedImage image;
            try {
                image = ImageIO.read(path.toFile());
            } catch (IOException e) {
                showPreviewError(path, "Не удалось прочитать файл: " + e.getMessage());
                return;
            }
            if (image == null) {
                showPreviewError(path, "Файл не является изображением поддерживаемого формата (PNG, JPG, GIF, BMP)");
                return;
            }

            long size;
            try {
                size = Files.size(path);
            } catch (IOException e) {
                showPreviewError(path, "Не удалось узнать размер файла: " + e.getMessage());
                return;
            }

            BufferedImage preview = ImageSupport.scaleToFit(image, PREVIEW_WIDTH - 20, PREVIEW_HEIGHT - 20);
            previewLabel.setIcon(new ImageIcon(preview));
            previewLabel.setText(null);

            selectedFile = path;
            fileInfoLabel.setText(path.getFileName() + " · " + image.getWidth() + "×" + image.getHeight()
                    + " · " + ImageSupport.formatSize(size));
            fileInfoLabel.setToolTipText(path.toAbsolutePath().toString());
            sendButton.setEnabled(true);
            setStatus("Файл выбран. Можно отправлять.", STATUS_SUCCESS);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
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

        new SwingWorker<UploadResult, Void>() {
            @Override
            protected UploadResult doInBackground() throws Exception {
                return ImageUploader.upload(host, port, file);
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    UploadResult result = get();
                    if (result.isSuccess()) {
                        setStatus("Файл отправлен. Сервер сохранил его как " + result.getMessage(),
                                STATUS_SUCCESS);
                    } else {
                        setStatus("Сервер отклонил файл: " + result.getMessage(), STATUS_ERROR);
                        JOptionPane.showMessageDialog(ClientFrame.this,
                                "Сервер отклонил файл:\n" + result.getMessage(),
                                "Ошибка сервера", JOptionPane.ERROR_MESSAGE);
                    }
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
}
