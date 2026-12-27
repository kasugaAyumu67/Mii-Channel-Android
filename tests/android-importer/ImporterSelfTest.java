import com.miichannel.android.importer.GameImporter;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Properties;

/** Offline test of the importer with the synthetic WAD from make_synthetic_wad.py. */
public class ImporterSelfTest {
    static int failures = 0;

    static void check(String name, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + name + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failures++;
    }

    static byte[] read(File f) throws IOException {
        return Files.readAllBytes(f.toPath());
    }

    static void expectFailure(String name, Runnable r) {
        try {
            r.run();
            check(name, false, "no lanzo excepcion");
        } catch (Exception e) {
            check(name, true, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    interface Action { void run() throws Exception; }

    static void expectThrow(String name, Action a) {
        try {
            a.run();
            check(name, false, "no lanzo excepcion");
        } catch (Exception e) {
            check(name, true, e.getMessage());
        }
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(new File(dir, "expected.properties"))) {
            p.load(in);
        }
        byte[] key = GameImporter.parseKey(p.getProperty("key"));
        String titleId = p.getProperty("title_id");
        int version = Integer.parseInt(p.getProperty("version"));
        String dolSha1 = p.getProperty("dol_sha1");
        byte[] dol = read(new File(dir, "boot.dol"));
        byte[] rfl = read(new File(dir, "RFL_Res.dat"));
        File work = Files.createTempDirectory("importer").toFile();
        GameImporter importer = new GameImporter(titleId, version, dolSha1);

        // 1. WAD directly
        File out1 = new File(work, "wad");
        importer.importWad(new File(dir, "test.wad"), key, out1);
        check("WAD: boot.dol identico", Arrays.equals(dol, read(new File(out1, "boot.dol"))), "");
        check("WAD: RFL_Res.dat en ruta nand", Arrays.equals(rfl,
                read(new File(out1, "nand/shared2/menu/FaceLib/RFL_Res.dat"))), "");
        check("WAD: no deja .part", new File(out1, "boot.dol.part").exists() == false, "");

        // 2. ZIP with extracted files
        File out2 = new File(work, "zip_extracted");
        importer.importZip(new File(dir, "extracted.zip"), out2, work, key);
        check("ZIP extraido: boot.dol identico", Arrays.equals(dol, read(new File(out2, "boot.dol"))), "");
        check("ZIP extraido: RFL identico", Arrays.equals(rfl,
                read(new File(out2, "nand/shared2/menu/FaceLib/RFL_Res.dat"))), "");

        // 3. ZIP containing the WAD
        File out3 = new File(work, "zip_wad");
        importer.importZip(new File(dir, "with_wad.zip"), out3, work, key);
        check("ZIP con WAD: boot.dol identico", Arrays.equals(dol, read(new File(out3, "boot.dol"))), "");
        check("ZIP con WAD: temporal borrado", !new File(work, "embedded.wad").exists(), "");

        // 4. Negative cases
        byte[] wrongKey = new byte[16];
        Arrays.fill(wrongKey, (byte) 0xAB);
        expectThrow("clave incorrecta rechazada", () ->
                importer.importWad(new File(dir, "test.wad"), wrongKey, new File(work, "bad1")));
        expectThrow("SHA-1 del DOL incorrecto rechazado", () ->
                new GameImporter(titleId, version, "0000000000000000000000000000000000000000")
                        .importWad(new File(dir, "test.wad"), key, new File(work, "bad2")));
        check("SHA-1 incorrecto no deja boot.dol", !new File(work, "bad2/boot.dol").exists(), "");
        expectThrow("titulo distinto rechazado", () ->
                new GameImporter("0001000248414341", version, dolSha1)
                        .importWad(new File(dir, "test.wad"), key, new File(work, "bad3")));
        expectThrow("ZIP sin WAD ni archivos rechazado", () -> {
            File z = new File(work, "empty.zip");
            try (java.util.zip.ZipOutputStream zo = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(z))) {
                zo.putNextEntry(new java.util.zip.ZipEntry("readme.txt"));
                zo.write("hola".getBytes());
                zo.closeEntry();
            }
            importer.importZip(z, new File(work, "bad4"), work, key);
        });
        expectThrow("WAD truncado rechazado", () -> {
            File t = new File(work, "trunc.wad");
            byte[] full = read(new File(dir, "test.wad"));
            Files.write(t.toPath(), Arrays.copyOf(full, full.length / 2));
            importer.importWad(t, key, new File(work, "bad5"));
        });
        expectThrow("clave con longitud incorrecta rechazada", () ->
                GameImporter.parseKey("0011"));

        // 5. Key parsing
        byte[] parsed = GameImporter.parseKey("00 01:02 03 04 05 06 07 08 09 0a 0b 0c 0d 0e 0f");
        check("parseKey acepta espacios y dos puntos", Arrays.equals(key, parsed), "");

        System.out.println(failures == 0 ? "ALL PASS" : failures + " FAILURES");
        System.exit(failures == 0 ? 0 : 1);
    }
}
