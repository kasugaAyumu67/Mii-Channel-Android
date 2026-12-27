package com.miichannel.android.importer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Puts the two files the runtime needs into the app data directory:
 *   boot.dol                                  (content 1 of the WAD)
 *   nand/shared2/menu/FaceLib/RFL_Res.dat     (inside content 3, a U8 archive)
 *
 * Accepts a WAD, or a ZIP holding either a WAD or the already extracted files.
 * The DOL is checked against its SHA-1 before anything is written.
 */
public final class GameImporter {

    public static final String CHANNEL_TITLE_ID = "0001000248414341";
    public static final int CHANNEL_VERSION = 6;
    public static final String CHANNEL_DOL_SHA1 = "5e0325b32438065bbc33fb82b755a250d93a9f9b";
    static final int CONTENT_DOL = 1;
    static final int CONTENT_EXTRA = 3;
    static final String DOL_FILE = "boot.dol";
    static final String RFL_FILE = "RFL_Res.dat";
    static final String RFL_REL = "nand/shared2/menu/FaceLib/RFL_Res.dat";

    private final String titleId;
    private final int titleVersion;
    private final String dolSha1;

    public GameImporter() {
        this(CHANNEL_TITLE_ID, CHANNEL_VERSION, CHANNEL_DOL_SHA1);
    }

    /** Parameterised for tests; the app always uses the no-argument constructor. */
    public GameImporter(String titleId, int titleVersion, String dolSha1) {
        this.titleId = titleId;
        this.titleVersion = titleVersion;
        this.dolSha1 = dolSha1;
    }

    /** Parses a 32-character hex common key (spaces and colons are ignored). */
    public static byte[] parseKey(String text) {
        String hex = text.replaceAll("[\\s:]", "");
        if (hex.length() != 32 || !hex.matches("[0-9a-fA-F]{32}")) {
            throw new IllegalArgumentException("La clave debe tener 32 caracteres hexadecimales");
        }
        byte[] out = new byte[16];
        for (int i = 0; i < 16; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    public void importWad(File wad, byte[] commonKey, File destDir)
            throws IOException, GeneralSecurityException {
        Set<Integer> wanted = new HashSet<>(Arrays.asList(CONTENT_DOL, CONTENT_EXTRA));
        WadReader.Wad w = WadReader.read(wad, commonKey, wanted);
        if (!titleId.equals(w.titleId) || w.titleVersion != titleVersion) {
            throw new IOException("WAD no reconocido: titulo " + w.titleId + " v" + w.titleVersion
                    + " (se esperaba " + titleId + " v" + titleVersion + ")");
        }
        byte[] dol = w.contents.get(CONTENT_DOL);
        byte[] rfl = U8Reader.findFile(w.contents.get(CONTENT_EXTRA), RFL_FILE);
        writeDol(destDir, dol);
        writeRfl(destDir, rfl);
    }

    /**
     * ZIP with a WAD inside, or with boot.dol and RFL_Res.dat already extracted.
     * {@code workDir} receives a temporary copy of a WAD found in the ZIP.
     */
    public void importZip(File zip, File destDir, File workDir, byte[] commonKey)
            throws IOException, GeneralSecurityException {
        byte[] dol = null;
        byte[] rfl = null;
        try (ZipFile zf = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory()) continue;
                String base = new File(e.getName()).getName().toLowerCase();
                if (base.endsWith(".wad")) {
                    File tmp = new File(workDir, "embedded.wad");
                    copyStream(zf.getInputStream(e), tmp);
                    try {
                        importWad(tmp, commonKey, destDir);
                    } finally {
                        tmp.delete();
                    }
                    return;
                }
                if (base.equals(DOL_FILE) || base.equals("main.dol")) {
                    dol = readAll(zf.getInputStream(e));
                } else if (base.equals(RFL_FILE.toLowerCase())) {
                    rfl = readAll(zf.getInputStream(e));
                }
            }
        }
        if (dol == null || rfl == null) {
            throw new IOException("El ZIP no contiene un WAD ni boot.dol y RFL_Res.dat");
        }
        writeDol(destDir, dol);
        writeRfl(destDir, rfl);
    }

    void writeDol(File destDir, byte[] dol) throws IOException {
        String digest = sha1Hex(dol);
        if (!digest.equals(dolSha1)) {
            throw new IOException("SHA-1 del DOL no coincide: " + digest + " (esperado " + dolSha1 + ")");
        }
        writeAtomic(new File(destDir, DOL_FILE), dol);
    }

    void writeRfl(File destDir, byte[] rfl) throws IOException {
        if (rfl.length == 0) throw new IOException("RFL_Res.dat vacio");
        writeAtomic(new File(destDir, RFL_REL), rfl);
    }

    static void writeAtomic(File target, byte[] data) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("No se puede crear " + parent);
        }
        File tmp = new File(target.getParentFile(), target.getName() + ".part");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.getFD().sync();
        }
        if (target.exists() && !target.delete()) throw new IOException("No se puede reemplazar " + target);
        if (!tmp.renameTo(target)) throw new IOException("No se puede escribir " + target);
    }

    static String sha1Hex(byte[] data) {
        try {
            return WadReader.hex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static byte[] readAll(InputStream in) throws IOException {
        try (InputStream is = in) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    /** Copies a stream to a file (used to stage the file the user picked). */
    public static void copyStream(InputStream in, File target) throws IOException {
        try (InputStream is = in; OutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
        }
    }
}
