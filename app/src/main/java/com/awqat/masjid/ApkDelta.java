package com.awqat.masjid;

import java.io.*;
import java.util.zip.ZipException;
import java.util.function.BooleanSupplier;

/** AQD1: positive literal length or negative copy length followed by a base offset. */
final class ApkDelta {
    private ApkDelta() {}

    static void apply(File base, File patch, File target, long size, BooleanSupplier active) throws IOException {
        try (RandomAccessFile source = new RandomAccessFile(base, "r");
             DataInputStream input = new DataInputStream(new BufferedInputStream(new FileInputStream(patch)));
             OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
            if (input.readInt() != 0x41514431) throw new ZipException("Unknown patch format");
            byte[] buffer = new byte[32768];
            long baseSize = source.length();
            int records = 0;
            while (size > 0) {
                if (++records > 131072) throw new ZipException("Too many records");
                int value = input.readInt();
                long length = Math.abs((long) value);
                if (length == 0 || length > size) throw new ZipException("Invalid segment length");
                DataInput data = input;
                if (value < 0) {
                    int offset = input.readInt();
                    if (offset < 0 || offset > baseSize - length) throw new ZipException("Invalid base range");
                    source.seek(offset);
                    data = source;
                }
                size -= length;
                while (length > 0) {
                    if (!active.getAsBoolean()) throw new InterruptedIOException("Cancelled");
                    int count = (int) Math.min(buffer.length, length);
                    data.readFully(buffer, 0, count);
                    out.write(buffer, 0, count);
                    length -= count;
                }
            }
            if (input.read() != -1) throw new ZipException("Trailing patch data");
        }
    }
}
