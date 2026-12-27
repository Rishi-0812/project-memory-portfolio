package com.projectmemory.documents;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileSystemDocumentStorageTest {
    @TempDir Path directory;

    @Test
    void readsExactStoredBytesAndRejectsPathTraversal() throws Exception {
        FileSystemDocumentStorage storage = new FileSystemDocumentStorage(directory.toString());
        String key = UUID.randomUUID().toString().replace("-", "") + ".pdf";
        byte[] bytes = "%PDF-fictional-test".getBytes();
        storage.write(key, bytes);
        if (Files.getFileStore(directory).supportsFileAttributeView("posix")) {
            assertThat(Files.getPosixFilePermissions(directory)).isEqualTo(Set.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE));
            assertThat(Files.getPosixFilePermissions(directory.resolve(key))).isEqualTo(Set.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        }
        try (var stream = storage.open(key)) { assertThat(stream.readAllBytes()).isEqualTo(bytes); }
        assertThatThrownBy(() -> storage.open("../private.pdf")).isInstanceOf(java.io.IOException.class);
        storage.delete(key);
        assertThatThrownBy(() -> storage.open(key)).isInstanceOf(java.io.IOException.class);
    }
}
