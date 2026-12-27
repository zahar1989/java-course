package lesson06.task1;

/**
 * Результат отправки файла на сервер.
 */
public final class UploadResult {
    private final boolean success;
    private final String message;

    private UploadResult(boolean success, String message) {
        this.success = success;
        this.message = message;
    }

    /**
     * Сервер принял и сохранил файл; {@code savedFileName} — новое имя на сервере.
     */
    public static UploadResult success(String savedFileName) {
        return new UploadResult(true, savedFileName);
    }

    /**
     * Сервер отклонил файл; {@code errorMessage} — причина.
     */
    public static UploadResult failure(String errorMessage) {
        return new UploadResult(false, errorMessage != null ? errorMessage : "Неизвестная ошибка");
    }

    public boolean isSuccess() {
        return success;
    }

    public String getMessage() {
        return message;
    }
}
