package com.miichannel.android;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.miichannel.android.importer.GameImporter;

import java.io.File;
import java.io.InputStream;

/**
 * Launcher. Imports boot.dol and RFL_Res.dat from a WAD or a ZIP picked with the system file picker,
 * then opens the game. The common key (for WADs) is typed here and kept in memory only.
 */
public class SetupActivity extends Activity {

    private static final int REQ_PICK = 1;

    private TextView status;
    private EditText keyField;
    private Button openGame;
    private Button btnWad;
    private Button btnZip;
    private final Handler ui = new Handler(Looper.getMainLooper());

    /** Same directory MainActivity gives the runtime. */
    static File dataDir(Context ctx) {
        File dir = ctx.getExternalFilesDir(null);
        if (dir == null) dir = ctx.getFilesDir();
        dir.mkdirs();
        return dir;
    }

    static boolean gameReady(Context ctx) {
        File dir = dataDir(ctx);
        return new File(dir, "boot.dol").isFile()
                && new File(dir, "nand/shared2/menu/FaceLib/RFL_Res.dat").isFile();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Importar Mii Channel");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView help = new TextView(this);
        help.setText("Elige tu WAD del Canal Mii, o un ZIP con el WAD dentro, o con boot.dol y "
                + "RFL_Res.dat ya extraidos.\n\nLa common key solo hace falta para WADs: escribela "
                + "aqui (32 caracteres hex). No se guarda.");
        help.setPadding(0, dp(8), 0, dp(12));
        root.addView(help);

        keyField = new EditText(this);
        keyField.setHint("Common key (32 hex), solo para WAD");
        keyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(keyField);

        btnWad = button("Importar WAD", v -> pick());
        root.addView(btnWad);
        btnZip = button("Importar ZIP", v -> pick());
        root.addView(btnZip);

        openGame = button("Abrir juego", v -> {
            startActivity(new Intent(this, MainActivity.class));
        });
        root.addView(openGame);

        status = new TextView(this);
        status.setPadding(0, dp(12), 0, 0);
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        refresh();
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(l);
        return b;
    }

    private void refresh() {
        boolean ready = gameReady(this);
        openGame.setEnabled(ready);
        status.setText(ready
                ? "Juego importado en:\n" + dataDir(this).getAbsolutePath()
                : "Todavia no hay juego importado.");
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_PICK);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        importFrom(data.getData());
    }

    private void importFrom(Uri uri) {
        final String name = displayName(uri);
        final String key = keyField.getText().toString().trim();
        final boolean isZip = name.toLowerCase().endsWith(".zip");
        setBusy(true, "Importando " + name + "...");

        new Thread(() -> {
            File work = new File(getCacheDir(), "import");
            work.mkdirs();
            File copy = new File(work, "source.bin");
            String result;
            try {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalStateException("No se puede leer el archivo elegido");
                    GameImporter.copyStream(in, copy);
                }
                GameImporter importer = new GameImporter();
                File dest = dataDir(this);
                if (isZip) {
                    importer.importZip(copy, dest, work, key.isEmpty() ? null : GameImporter.parseKey(key));
                } else {
                    if (key.isEmpty()) throw new IllegalArgumentException("Escribe la common key para importar un WAD");
                    importer.importWad(copy, GameImporter.parseKey(key), dest);
                }
                result = null;
            } catch (Exception e) {
                result = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            } finally {
                deleteRecursively(work);
            }
            final String error = result;
            ui.post(() -> {
                setBusy(false, null);
                if (error == null) {
                    refresh();
                    status.setText("Importacion correcta.\n" + status.getText());
                } else {
                    refresh();
                    status.setText("Error: " + error + "\n\n" + status.getText());
                }
            });
        }, "importer").start();
    }

    private void setBusy(boolean busy, String message) {
        btnWad.setEnabled(!busy);
        btnZip.setEnabled(!busy);
        openGame.setEnabled(!busy && gameReady(this));
        if (message != null) status.setText(message);
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (col >= 0) return c.getString(col);
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : "archivo";
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursively(k);
        f.delete();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
