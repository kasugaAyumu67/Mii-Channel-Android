package com.miichannel.android.importer;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Reads a retail Wii WAD. The title key is stored encrypted in the ticket: it is decrypted with the
 * common key, and each content is decrypted with the title key. The common key is an input: it is
 * not bundled and this class never stores it.
 *
 * Layout (all sections aligned to 0x40): header 0x20, certificate chain, ticket, TMD, contents.
 * Offsets match tools/extract_mii_data.py and libWiiPy.
 */
public final class WadReader {

    static final int HEADER_SIZE = 0x20;
    static final int ALIGN = 0x40;
    static final int TICKET_TITLE_KEY = 0x1BF;
    static final int TICKET_TITLE_ID = 0x1DC;
    static final int TICKET_KEY_INDEX = 0x1F1;
    static final int TICKET_MIN_SIZE = 0x1F2;
    static final int TMD_TITLE_ID = 0x18C;
    static final int TMD_VERSION = 0x1DC;
    static final int TMD_CONTENT_COUNT = 0x1DE;
    static final int TMD_RECORDS = 0x1E4;
    static final int RECORD_SIZE = 36;

    /** Result of reading a WAD: its title and the wanted contents, keyed by content index. */
    public static final class Wad {
        public final String titleId;
        public final int titleVersion;
        public final Map<Integer, byte[]> contents;

        Wad(String titleId, int titleVersion, Map<Integer, byte[]> contents) {
            this.titleId = titleId;
            this.titleVersion = titleVersion;
            this.contents = contents;
        }
    }

    private WadReader() {}

    public static Wad read(File file, byte[] commonKey, Set<Integer> wantedIndices)
            throws IOException, GeneralSecurityException {
        if (commonKey == null || commonKey.length != 16) {
            throw new IllegalArgumentException("La common key debe tener 16 bytes");
        }
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            if (length < HEADER_SIZE) throw new IOException("WAD demasiado pequeno");
            byte[] header = readAt(raf, 0, HEADER_SIZE);
            if (be32(header, 0) != HEADER_SIZE) throw new IOException("Cabecera WAD no valida");
            long certSize = be32(header, 0x08) & 0xFFFFFFFFL;
            long ticketSize = be32(header, 0x10) & 0xFFFFFFFFL;
            long tmdSize = be32(header, 0x14) & 0xFFFFFFFFL;
            long dataSize = be32(header, 0x18) & 0xFFFFFFFFL;

            long ticketOff = align(HEADER_SIZE) + align(certSize);
            long tmdOff = ticketOff + align(ticketSize);
            long dataOff = tmdOff + align(tmdSize);
            if (dataOff > length || dataOff + dataSize > length) {
                throw new IOException("WAD truncado o con secciones fuera de rango");
            }
            if (ticketSize < TICKET_MIN_SIZE || tmdSize < TMD_RECORDS) {
                throw new IOException("Ticket o TMD demasiado pequenos");
            }

            byte[] ticket = readAt(raf, ticketOff, (int) ticketSize);
            int keyIndex = ticket[TICKET_KEY_INDEX] & 0xFF;
            if (keyIndex != 0) {
                throw new IOException("Solo se soporta la common key retail (indice 0), no vWii/Korea");
            }
            byte[] ticketTitleId = slice(ticket, TICKET_TITLE_ID, 8);
            byte[] encTitleKey = slice(ticket, TICKET_TITLE_KEY, 16);
            byte[] titleKey = aesCbc(Cipher.DECRYPT_MODE, commonKey,
                    concat(ticketTitleId, new byte[8]), encTitleKey);

            byte[] tmd = readAt(raf, tmdOff, (int) tmdSize);
            String titleId = hex(slice(tmd, TMD_TITLE_ID, 8));
            if (!titleId.equals(hex(ticketTitleId))) {
                throw new IOException("Titulo del ticket y del TMD no coinciden");
            }
            int titleVersion = (tmd[TMD_VERSION] & 0xFF) << 8 | (tmd[TMD_VERSION + 1] & 0xFF);
            int count = (tmd[TMD_CONTENT_COUNT] & 0xFF) << 8 | (tmd[TMD_CONTENT_COUNT + 1] & 0xFF);
            if (TMD_RECORDS + (long) count * RECORD_SIZE > tmdSize) {
                throw new IOException("TMD con mas contenidos de los que caben");
            }

            Map<Integer, byte[]> out = new HashMap<>();
            long cursor = dataOff;
            for (int i = 0; i < count; i++) {
                int base = TMD_RECORDS + i * RECORD_SIZE;
                int index = (tmd[base + 4] & 0xFF) << 8 | (tmd[base + 5] & 0xFF);
                long size = 0;
                for (int b = 0; b < 8; b++) size = (size << 8) | (tmd[base + 8 + b] & 0xFF);
                byte[] expectedHash = slice(tmd, base + 16, 20);

                long encSize = align(size);
                if (cursor + encSize > length) throw new IOException("Contenido " + index + " truncado");
                if (wantedIndices.contains(index)) {
                    byte[] enc = readAt(raf, cursor, (int) encSize);
                    byte[] iv = new byte[16];
                    iv[0] = (byte) (index >>> 8);
                    iv[1] = (byte) index;
                    byte[] dec = slice(aesCbc(Cipher.DECRYPT_MODE, titleKey, iv, enc), 0, (int) size);
                    byte[] digest = MessageDigest.getInstance("SHA-1").digest(dec);
                    if (!MessageDigest.isEqual(digest, expectedHash)) {
                        throw new IOException("Hash SHA-1 del contenido " + index + " no coincide");
                    }
                    out.put(index, dec);
                }
                cursor += encSize;
            }
            for (int index : wantedIndices) {
                if (!out.containsKey(index)) throw new IOException("El WAD no contiene el contenido " + index);
            }
            return new Wad(titleId, titleVersion, out);
        }
    }

    static byte[] aesCbc(int mode, byte[] key, byte[] iv, byte[] data) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return c.doFinal(data);
    }

    static long align(long n) {
        return (n + ALIGN - 1) & ~(long) (ALIGN - 1);
    }

    static byte[] readAt(RandomAccessFile raf, long off, int len) throws IOException {
        byte[] buf = new byte[len];
        raf.seek(off);
        raf.readFully(buf);
        return buf;
    }

    static int be32(byte[] b, int off) {
        return (b[off] & 0xFF) << 24 | (b[off + 1] & 0xFF) << 16 | (b[off + 2] & 0xFF) << 8 | (b[off + 3] & 0xFF);
    }

    static byte[] slice(byte[] b, int off, int len) {
        byte[] r = new byte[len];
        System.arraycopy(b, off, r, 0, len);
        return r;
    }

    static byte[] concat(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x & 0xFF));
        return sb.toString();
    }
}
