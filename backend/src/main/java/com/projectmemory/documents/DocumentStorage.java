package com.projectmemory.documents;

import java.io.IOException;
import java.io.InputStream;

/** Opaque-key storage contract; callers never construct filesystem paths. */
public interface DocumentStorage {
    void write(String key, byte[] content) throws IOException;
    InputStream open(String key) throws IOException;
    void delete(String key) throws IOException;
}
