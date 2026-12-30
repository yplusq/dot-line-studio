package com.dotline.studio.export;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * APK-compliant ZIP writer that preserves 4-byte alignment for STORED entries
 * (required for resources.arsc & PNGs on Android 11+) and splits output into
 * exact sections required for APK Signature Scheme v2 signing.
 */
public class AlignedZipWriter {
    public static class Sections {
        public final byte[] contents;
        public final byte[] centralDirectory;
        public final byte[] eocd; // 22 bytes

        Sections(byte[] contents, byte[] centralDirectory, byte[] eocd) {
            this.contents = contents;
            this.centralDirectory = centralDirectory;
            this.eocd = eocd;
        }
    }

    private static class Record {
        final String name;
        final byte[] nameBytes;
        final int method;
        final int crc;
        final int compressedSize;
        final int uncompressedSize;
        final int localHeaderOffset;

        Record(String name, byte[] nameBytes, int method, int crc,
               int compressedSize, int uncompressedSize, int localHeaderOffset) {
            this.name = name;
            this.nameBytes = nameBytes;
            this.method = method;
            this.crc = crc;
            this.compressedSize = compressedSize;
            this.uncompressedSize = uncompressedSize;
            this.localHeaderOffset = localHeaderOffset;
        }
    }

    private final ByteArrayOutputStream contents = new ByteArrayOutputStream();
    private final List<Record> records = new ArrayList<>();

    public void addEntry(String name, byte[] data, boolean storeUncompressed) throws IOException {
        addEntry(name, data, storeUncompressed, 4);
    }

    public void addEntry(String name, byte[] data, boolean storeUncompressed, int alignment) throws IOException {
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        CRC32 crc32 = new CRC32();
        crc32.update(data);
        int crc = (int) crc32.getValue();

        int method;
        byte[] payload;
        if (storeUncompressed) {
            method = 0; // STORED
            payload = data;
        } else {
            byte[] deflated = deflateRaw(data);
            if (deflated.length < data.length) {
                method = 8; // DEFLATED
                payload = deflated;
            } else {
                method = 0;
                payload = data;
            }
        }

        int localHeaderOffset = contents.size();
        int padLen = 0;
        if (method == 0 && alignment > 1) {
            int headerNoExtraEnd = localHeaderOffset + 30 + nameBytes.length;
            int rem = headerNoExtraEnd % alignment;
            if (rem != 0) {
                padLen = alignment - rem;
            }
        }

        ByteBuffer lfh = ByteBuffer.allocate(30 + nameBytes.length + padLen)
                .order(ByteOrder.LITTLE_ENDIAN);
        lfh.putInt(0x04034b50); // signature
        lfh.putShort((short) 20); // version needed
        lfh.putShort((short) 0);  // flags
        lfh.putShort((short) method);
        lfh.putShort((short) 0);  // mod time
        lfh.putShort((short) 0x5421); // mod date (fixed deterministic)
        lfh.putInt(crc);
        lfh.putInt(payload.length);
        lfh.putInt(data.length);
        lfh.putShort((short) nameBytes.length);
        lfh.putShort((short) padLen);
        lfh.put(nameBytes);
        for (int i = 0; i < padLen; i++) lfh.put((byte) 0);

        contents.write(lfh.array());
        contents.write(payload);

        records.add(new Record(name, nameBytes, method, crc, payload.length, data.length, localHeaderOffset));
    }

    public Sections finish() throws IOException {
        ByteArrayOutputStream cd = new ByteArrayOutputStream();
        for (Record r : records) {
            ByteBuffer cdh = ByteBuffer.allocate(46 + r.nameBytes.length)
                    .order(ByteOrder.LITTLE_ENDIAN);
            cdh.putInt(0x02014b50);
            cdh.putShort((short) 20); // version made by
            cdh.putShort((short) 20); // version needed
            cdh.putShort((short) 0);  // flags
            cdh.putShort((short) r.method);
            cdh.putShort((short) 0);
            cdh.putShort((short) 0x5421);
            cdh.putInt(r.crc);
            cdh.putInt(r.compressedSize);
            cdh.putInt(r.uncompressedSize);
            cdh.putShort((short) r.nameBytes.length);
            cdh.putShort((short) 0); // extra len
            cdh.putShort((short) 0); // comment len
            cdh.putShort((short) 0); // disk start
            cdh.putShort((short) 0); // internal attrs
            cdh.putInt(0);           // external attrs
            cdh.putInt(r.localHeaderOffset);
            cdh.put(r.nameBytes);
            cd.write(cdh.array());
        }

        byte[] contentBytes = contents.toByteArray();
        byte[] cdBytes = cd.toByteArray();

        ByteBuffer eocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0x06054b50);
        eocd.putShort((short) 0); // disk number
        eocd.putShort((short) 0); // cd disk
        eocd.putShort((short) records.size());
        eocd.putShort((short) records.size());
        eocd.putInt(cdBytes.length);
        eocd.putInt(contentBytes.length);
        eocd.putShort((short) 0); // comment length

        return new Sections(contentBytes, cdBytes, eocd.array());
    }

    private static byte[] deflateRaw(byte[] input) {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        deflater.setInput(input);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, input.length / 2));
        byte[] buf = new byte[8192];
        while (!deflater.finished()) {
            int n = deflater.deflate(buf);
            if (n > 0) out.write(buf, 0, n);
        }
        deflater.end();
        return out.toByteArray();
    }
}
