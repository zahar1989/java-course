package lesson06.task2;

import java.awt.Dimension;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;

/** Окно просмотра выбранной картинки. */
public class ImageViewerFrame extends JFrame {
    public ImageViewerFrame(Path file, BufferedImage image, int cascadeIndex) {
        super("Просмотр: " + file.getFileName() + " (" + image.getWidth() + "×" + image.getHeight() + ")");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JLabel imageLabel = new JLabel(new ImageIcon(image), SwingConstants.CENTER);
        JScrollPane scrollPane = new JScrollPane(imageLabel);
        add(scrollPane);

        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        int maxWidth = Math.max(320, (int) (screen.width * 0.85));
        int maxHeight = Math.max(240, (int) (screen.height * 0.85));
        scrollPane.setPreferredSize(new Dimension(
                Math.min(image.getWidth() + 24, maxWidth),
                Math.min(image.getHeight() + 24, maxHeight)));

        pack();
        setLocationRelativeTo(null);
        Point location = getLocation();
        int shift = (cascadeIndex % 6) * 28;
        setLocation(Math.max(0, location.x - 60 + shift), Math.max(0, location.y - 40 + shift));
    }
}
