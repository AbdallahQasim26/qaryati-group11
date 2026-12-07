package com.group11.qaryati.export;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Keeps the preflighted response below the cap without buffer growth copies. */
final class BoundedExportBuffer extends OutputStream {
    private static final int CHUNK_SIZE = 64 * 1024;
    private final List<byte[]> chunks = new ArrayList<>();
    private int size;
    private boolean limitExceeded;

    @Override
    public void write(int value) {
        requireSpace(1);
        tail()[size % CHUNK_SIZE] = (byte) value;
        size++;
    }

    @Override
    public void write(byte[] bytes, int offset, int length) {
        Objects.checkFromIndexSize(offset, length, bytes.length);
        requireSpace(length);
        int end = offset + length;
        while (offset < end) {
            int position = size % CHUNK_SIZE;
            int copy = Math.min(end - offset, CHUNK_SIZE - position);
            System.arraycopy(bytes, offset, tail(), position, copy);
            size += copy;
            offset += copy;
        }
    }

    private byte[] tail() {
        int index = size / CHUNK_SIZE;
        if (index == chunks.size()) chunks.add(new byte[CHUNK_SIZE]);
        return chunks.get(index);
    }

    void writeTo(OutputStream output) throws IOException {
        int remaining = size;
        for (byte[] chunk : chunks) {
            int length = Math.min(remaining, chunk.length);
            output.write(chunk, 0, length);
            remaining -= length;
        }
    }

    int size() {
        return size;
    }

    private void requireSpace(int length) {
        if (length > ExportSizeBudget.MAX_BYTES - size) {
            limitExceeded = true;
            throw ExportSizeBudget.tooLarge();
        }
    }

    boolean limitExceeded() {
        return limitExceeded;
    }
}
