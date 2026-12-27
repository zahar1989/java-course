package lesson06.task2;

/**
 * Файл передан, но его содержимое не является корректным изображением.
 */
public class InvalidImageException extends java.io.IOException {
    private static final long serialVersionUID = 1L;

    public InvalidImageException(String message) {
        super(message);
    }

    public InvalidImageException(String message, Throwable cause) {
        super(message, cause);
    }
}
