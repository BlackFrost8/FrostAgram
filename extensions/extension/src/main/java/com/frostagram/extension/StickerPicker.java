package com.frostagram.extension;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Asks for pictures for {@link Stickers}, in the phone's gallery with all its albums, or among its
 * files with all their folders. Only those picked there can be read, and only while this is open. It
 * shows nothing itself. The Cellar stickers patch declares it.
 */
public final class StickerPicker extends Activity {

    private static final int PICK = 1;
    /** Not only PNGs: many a sticker that looks like one is a WebP. */
    private static final String TYPE = "image/*", FILES = "files";

    static void open(Context context, boolean files) {
        context.startActivity(new Intent(context, StickerPicker.class).putExtra(FILES, files));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Made again while the picker is open: that one answers to this.
        if (state != null) return;
        int room = Stickers.MOST - Stickers.all().size();
        if (room <= 0) finish();
        else if (getIntent().getBooleanExtra(FILES, false) ? !ask(files()) && !ask(gallery()) : !ask(gallery()) && !ask(picker(room)) && !ask(files())) finish();
    }

    private boolean ask(Intent intent) {
        if (intent == null) return false;
        try {
            startActivityForResult(intent, PICK);
            return true;
        } catch (Throwable t) {
            Log.w("FrostAgram", "No picker for pictures", t);
            return false;
        }
    }

    /** The gallery app itself, which knows every album. */
    private static Intent gallery() {
        return new Intent(Intent.ACTION_PICK).setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, TYPE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    }

    /** Android's own, for a phone without one. */
    private static Intent picker(int room) {
        if (Build.VERSION.SDK_INT < 33) return null;
        Intent intent = new Intent(MediaStore.ACTION_PICK_IMAGES).setType(TYPE);
        room = Math.min(room, MediaStore.getPickImagesMaxLimit());
        // It wants none at all for a single one.
        return room > 1 ? intent.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, room) : intent;
    }

    private static Intent files() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(TYPE).addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        List<Uri> picked = new ArrayList<>();
        if (result == RESULT_OK && data != null) {
            ClipData several = data.getClipData();
            for (int i = 0; several != null && i < several.getItemCount(); i++) picked.add(several.getItemAt(i).getUri());
            if (picked.isEmpty() && data.getData() != null) picked.add(data.getData());
        }
        if (picked.isEmpty()) {
            finish();
            return;
        }
        int room = Stickers.MOST - Stickers.all().size();
        new Thread(() -> {
            List<String> files = new ArrayList<>();
            boolean failed = false;
            for (Uri uri : picked) {
                if (files.size() >= room) break;
                String file = null;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in != null) file = Stickers.keep(this, in);
                } catch (Throwable t) {
                    Log.w("FrostAgram", "Sticker not made", t);
                }
                if (file != null) files.add(file);
                else failed = true;
            }
            String problem = failed ? "That picture could not be opened" : picked.size() > room ? "There is room for " + Stickers.MOST : null;
            runOnUiThread(() -> {
                Stickers.add(files);
                if (problem != null) Toast.makeText(getApplicationContext(), problem, Toast.LENGTH_SHORT).show();
                finish();
            });
        }, "FrostStickers").start();
    }
}
