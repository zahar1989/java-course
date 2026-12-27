package lesson06.task2;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import lesson06.common.ImageSupport;

/**
 * Окно сервера: показывает список файлов папки {@code images} и открывает
 * выбранную картинку в новом окне.
 */
public class ServerFrame extends JFrame implements ImageServer.Listener {
    private static final Color STATUS_NORMAL = new Color(0x33, 0x33, 0x33);
    private static final Color STATUS_ERROR = new Color(0xB0, 0x1C, 0x1C);

    private final ImageStorage storage;
    private final DefaultListModel<String> listModel = new DefaultListModel<>();
    private final JList<String> fileList = new JList<>(listModel);
    private final JLabel countLabel = new JLabel("Файлов: 0");
    private final JLabel statusLabel = new JLabel(" ");

    private ImageServer server;
    private int viewerCounter;
    private int viewerRequest;
    private boolean updatingList;

    public ServerFrame(ImageStorage storage) throws IOException {
        super("Сервер приёма изображений");
        this.storage = storage;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JLabel titleLabel = new JLabel("Принятые изображения");
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 16f));
        countLabel.setFont(countLabel.getFont().deriveFont(Font.PLAIN, 13f));

        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(BorderFactory.createEmptyBorder(10, 12, 8, 12));
        header.add(titleLabel, BorderLayout.WEST);
        header.add(countLabel, BorderLayout.EAST);

        fileList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        fileList.setFixedCellHeight(28);
        fileList.setFont(fileList.getFont().deriveFont(Font.PLAIN, 14f));
        fileList.setVisibleRowCount(12);

        JScrollPane scrollPane = new JScrollPane(fileList);
        scrollPane.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(0, 12, 0, 12),
                BorderFactory.createTitledBorder(
                        "Файлы в папке images — выберите файл, чтобы открыть его в новом окне")));

        statusLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0xD0, 0xD0, 0xD0)),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)));
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.PLAIN, 12f));
        statusLabel.setForeground(STATUS_NORMAL);

        add(header, BorderLayout.NORTH);
        add(scrollPane, BorderLayout.CENTER);
        add(statusLabel, BorderLayout.SOUTH);

        loadExistingImages();

        fileList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting() || updatingList) {
                return;
            }
            String name = fileList.getSelectedValue();
            if (name == null) {
                return;
            }
            // Снимаем выделение, чтобы тот же файл можно было открыть повторно.
            SwingUtilities.invokeLater(fileList::clearSelection);
            openViewer(name);
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (server != null) {
                    server.close();
                }
            }
        });

        setPreferredSize(new Dimension(600, 440));
        pack();
        setMinimumSize(new Dimension(420, 300));
        setLocationRelativeTo(null);
    }

    /** Запускает сервер на указанном порту. */
    public void startServer(int port) throws IOException {
        if (server != null) {
            throw new IllegalStateException("Сервер уже запущен");
        }
        ImageServer newServer = new ImageServer(port, storage, this);
        newServer.start();
        server = newServer;
        setTitle("Сервер приёма изображений — порт " + newServer.getPort());
        setStatus("Сервер запущен на порту " + newServer.getPort()
                + " · папка: " + storage.getImagesDir(), false);
    }

    private void loadExistingImages() throws IOException {
        List<Path> images = storage.listImages();
        updatingList = true;
        try {
            listModel.clear();
            for (Path image : images) {
                listModel.addElement(image.getFileName().toString());
            }
        } finally {
            updatingList = false;
        }
        updateCount();
    }

    /** Вызывается из потока-обработчика клиента, поэтому обновляем список в EDT. */
    @Override
    public void onImageSaved(final Path file) {
        SwingUtilities.invokeLater(() -> {
            String name = file.getFileName().toString();
            updatingList = true;
            try {
                fileList.clearSelection();
                listModel.add(0, name);
            } finally {
                updatingList = false;
            }
            fileList.ensureIndexIsVisible(0);
            updateCount();

            String sizeText = "";
            try {
                sizeText = " (" + ImageSupport.formatSize(Files.size(file)) + ")";
            } catch (IOException ignored) {
                // файл уже сохранён, размер не обязателен
            }
            setStatus("Принят новый файл: " + name + sizeText, false);
        });
    }

    @Override
    public void onClientError(final String message) {
        SwingUtilities.invokeLater(() -> setStatus(message, true));
    }

    private void updateCount() {
        countLabel.setText("Файлов: " + listModel.size());
    }

    private void setStatus(String text, boolean error) {
        statusLabel.setText(text);
        statusLabel.setForeground(error ? STATUS_ERROR : STATUS_NORMAL);
    }

    /**
     * Читает картинку в фоновом потоке, чтобы большой файл не подвешивал
     * интерфейс, и открывает окно просмотра в EDT.
     */
    private void openViewer(String name) {
        final Path file = storage.getImagesDir().resolve(name);
        final int request = ++viewerRequest;
        setStatus("Открываю " + name + "…", false);

        new SwingWorker<BufferedImage, Void>() {
            @Override
            protected BufferedImage doInBackground() throws Exception {
                BufferedImage image = ImageIO.read(file.toFile());
                if (image == null) {
                    throw new IOException("Файл не является изображением поддерживаемого формата");
                }
                return image;
            }

            @Override
            protected void done() {
                if (request != viewerRequest) {
                    return; // пользователь уже выбрал другой файл
                }
                try {
                    BufferedImage image = get();
                    new ImageViewerFrame(file, image, viewerCounter++).setVisible(true);
                    setStatus("Открыт файл: " + name, false);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    String reason = cause.getMessage() != null ? cause.getMessage() : cause.toString();
                    setStatus("Не удалось открыть " + name + ": " + reason, true);
                    JOptionPane.showMessageDialog(ServerFrame.this,
                            "Не удалось открыть «" + name + "»:\n" + reason,
                            "Ошибка", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }
}
