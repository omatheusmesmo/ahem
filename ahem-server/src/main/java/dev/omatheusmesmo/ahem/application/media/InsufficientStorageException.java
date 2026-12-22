package dev.omatheusmesmo.ahem.application.media;

public class InsufficientStorageException extends RuntimeException {

    public InsufficientStorageException() {
        super("There is not enough free space to store this file. Ahem keeps a reserve free so that the database can"
                + " keep working. Delete media you no longer need, or ask the administrator to free space.");
    }
}
