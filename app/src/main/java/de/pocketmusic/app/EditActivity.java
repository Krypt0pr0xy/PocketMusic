package de.pocketmusic.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.ImageView;

import de.pocketmusic.app.Library.Track;

import java.io.IOException;

/** Titel, Interpret, Album und Cover ändern. Gilt nur in PocketMusic, die Datei bleibt, wie sie ist. */
public final class EditActivity extends BaseActivity {
    private Track track;
    private ImageView cover;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String id = getIntent().getStringExtra("id");
        track = id == null ? null : Library.get().byId(id);
        if (track == null) {
            finish();
            return;
        }
        scrollScreen("Bearbeiten");
        cover = new ImageView(this);
        cover.setBackground(Ui.round(this, Ui.SURFACE));
        cover.setMinimumHeight(Ui.dp(this, 160));
        cover.setMaxHeight(Ui.dp(this, 160));
        cover.setAdjustViewBounds(true);
        add(cover);
        showCover();
        add(Ui.row(this, Ui.button(this, "Bild wählen", false, v -> pick()), Ui.button(this, "Original", false, v -> {
            Edits.cover(track).delete();
            coverChanged();
        })));
        EditText title = field("Titel", track.display()), artist = field("Interpret", track.artist), album = field("Album", track.album);
        add(Ui.button(this, "Speichern", true, v -> {
            Library.get().edit(track, title.getText().toString(), artist.getText().toString(), album.getText().toString());
            Player.get().edited();
            finish();
        }));
        add(Ui.text(this, "Datei: " + track.rel + "\nDie Änderungen gelten in PocketMusic, die Datei selbst bleibt unverändert.", 14, Ui.MUTED));
    }

    private EditText field(String name, String value) {
        add(Ui.section(this, name));
        EditText e = add(Ui.edit(this, name));
        e.setText(value);
        return e;
    }

    private void showCover() {
        cover.setImageDrawable(Ui.icon(this, R.drawable.ic_note, Ui.SURFACE_PRESSED));
        new Thread(() -> {
            final android.graphics.Bitmap x = Covers.load(this, track, 700);
            if (x != null) Ui.MAIN.post(() -> cover.setImageBitmap(x));
        }, "cover").start();
    }

    private void coverChanged() {
        showCover();
        Player.get().edited();
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, 1);
        } catch (android.content.ActivityNotFoundException e) {
            Ui.toast(this, "Auf diesem Handy gibt es keine Bildauswahl.");
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        final Uri u = result == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (u == null || track == null) return;
        new Thread(() -> {
            try {
                Covers.save(this, track, u);
                Ui.MAIN.post(this::coverChanged);
            } catch (IOException | RuntimeException e) {
                Ui.toast(this, "Das Bild lässt sich nicht öffnen.");
            }
        }, "cover").start();
    }
}
