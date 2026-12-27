package com.miichannel.android.importer;

import java.io.IOException;

/**
 * Looks up a file in a U8 archive (the format of content 3 of the Mii Channel WAD).
 * Same walk as read_u8_file() in tools/extract_mii_data.py.
 */
public final class U8Reader {

    private static final byte[] MAGIC = {'U', (byte) 0xAA, '8', '-'};

    private U8Reader() {}

    /** Returns the bytes of the first file called {@code name}, or throws if it is absent. */
    public static byte[] findFile(byte[] archive, String name) throws IOException {
        if (archive.length < 12) throw new IOException("Archivo U8 demasiado pequeno");
        for (int i = 0; i < 4; i++) {
            if (archive[i] != MAGIC[i]) throw new IOException("El contenido no es un archivo U8");
        }
        int root = WadReader.be32(archive, 4);
        if (root < 0 || root + 12 > archive.length) throw new IOException("Nodo raiz U8 fuera de rango");
        int nodeCount = WadReader.be32(archive, root + 8);
        if (nodeCount <= 0 || (long) root + (long) nodeCount * 12 > archive.length) {
            throw new IOException("Tabla de nodos U8 no valida");
        }
        int names = root + nodeCount * 12;
        for (int i = 0; i < nodeCount; i++) {
            int node = root + i * 12;
            boolean isFile = archive[node] == 0;
            int nameOff = (archive[node + 1] & 0xFF) << 16 | (archive[node + 2] & 0xFF) << 8 | (archive[node + 3] & 0xFF);
            int end = names + nameOff;
            while (end < archive.length && archive[end] != 0) end++;
            if (end >= archive.length) throw new IOException("Nombre U8 sin terminar");
            String entry = new String(archive, names + nameOff, end - (names + nameOff), "UTF-8");
            if (isFile && entry.equals(name)) {
                int dataOff = WadReader.be32(archive, node + 4);
                int size = WadReader.be32(archive, node + 8);
                if (dataOff < 0 || size < 0 || (long) dataOff + size > archive.length) {
                    throw new IOException("Datos de " + name + " fuera de rango");
                }
                return WadReader.slice(archive, dataOff, size);
            }
        }
        throw new IOException(name + " no encontrado en el archivo U8");
    }
}
