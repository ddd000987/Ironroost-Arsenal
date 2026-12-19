package tw.sunlittown.ironroost.store;

/** The data could not be read or written. The message is meant for the server owner. */
public final class StorageException extends Exception {

    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
