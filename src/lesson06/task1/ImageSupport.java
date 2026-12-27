package lesson06.task1;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Locale;

/**
 * Вспомогательные методы для работы с изображениями и размерами файлов.
 */
public final class ImageSupport {
    private ImageSupport() {
    }

    /**
     * Форматирует размер файла в понятном виде: «512 Б», «1,5 КБ», «2,3 МБ».
     */
    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.ROOT, "%.1f КБ", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.ROOT, "%.1f МБ", mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.ROOT, "%.2f ГБ", gb);
    }

    /**
     * Уменьшает изображение так, чтобы оно поместилось в прямоугольник
     * {@code maxWidth × maxHeight}, сохраняя пропорции. Маленькие изображения
     * не увеличиваются.
     */
    public static BufferedImage scaleToFit(BufferedImage source, int maxWidth, int maxHeight) {
        if (source == null) {
            throw new IllegalArgumentException("source == null");
        }
        if (maxWidth <= 0 || maxHeight <= 0) {
            throw new IllegalArgumentException("Некорректные размеры: " + maxWidth + "x" + maxHeight);
        }
        int width = source.getWidth();
        int height = source.getHeight();
        double scale = Math.min(1.0, Math.min((double) maxWidth / width, (double) maxHeight / height));
        int newWidth = Math.max(1, (int) Math.round(width * scale));
        int newHeight = Math.max(1, (int) Math.round(height * scale));

        int type = source.getColorModel().hasAlpha()
                ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_INT_RGB;
        BufferedImage result = new BufferedImage(newWidth, newHeight, type);
        Graphics2D g = result.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, newWidth, newHeight, null);
        } finally {
            g.dispose();
        }
        return result;
    }
}
