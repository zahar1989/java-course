package lesson06.task1;

/**
 * Статус ответа сервера: код ({@code READY}, {@code OK} или {@code ERROR})
 * и поясняющее сообщение.
 */
public final class StatusMessage {
    private final String status;
    private final String message;

    public StatusMessage(String status, String message) {
        this.status = status;
        this.message = message;
    }

    public String getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public boolean isReady() {
        return Protocol.READY.equals(status);
    }

    public boolean isOk() {
        return Protocol.OK.equals(status);
    }

    public boolean isError() {
        return Protocol.ERROR.equals(status);
    }

    @Override
    public String toString() {
        return "StatusMessage{status='" + status + "', message='" + message + "'}";
    }
}
