package com.projectmemory.documents;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class FileSystemDocumentStorage implements DocumentStorage {
    private final Path root;

    public FileSystemDocumentStorage(@Value("${project-memory.documents.storage-root}") String directory) {
        root = Path.of(directory).toAbsolutePath().normalize();
    }

    private Path path(String key) throws IOException {
        if (!key.matches("[a-f0-9]{32}\\.pdf")) throw new IOException("Invalid storage key");
        Files.createDirectories(root);
        if (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Storage root is unavailable");
        }
        if (Files.getFileStore(root).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(root, Set.of(PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE));
        }
        return root.resolve(key);
    }

    @Override
    public void write(String key, byte[] content) throws IOException {
        Path destination = path(key);
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Storage key collision");
        Path temporary = Files.createTempFile(root, ".upload-", ".tmp");
        try {
            restrict(temporary);
            Files.write(temporary, content);
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            restrict(destination);
        } catch (IOException failure) {
            Files.deleteIfExists(destination);
            throw failure;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    @Override
    public InputStream open(String key) throws IOException {
        Path file = path(key);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Stored file unavailable");
        return Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public void delete(String key) throws IOException {
        Files.deleteIfExists(path(key));
    }

    private void restrict(Path file) throws IOException {
        if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(file, Set.of(PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE));
        }
    }
}
