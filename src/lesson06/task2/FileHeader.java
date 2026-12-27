package lesson06.task2;

/**
 * Заголовок передаваемого файла: исходное имя и размер в байтах.
 */
public final class FileHeader {
    private final String fileName;
    private final long fileSize;

    public FileHeader(String fileName, long fileSize) {
        this.fileName = fileName;
        this.fileSize = fileSize;
    }

    public String getFileName() {
        return fileName;
    }

    public long getFileSize() {
        return fileSize;
    }

    @Override
    public String toString() {
        return "FileHeader{fileName='" + fileName + "', fileSize=" + fileSize + "}";
    }
}
