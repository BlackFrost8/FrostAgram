package com.frostagram.extension;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.function.Consumer;

/**
 * The two pages that change what is in the cellar: one for {@link Stickers}, one for its jars and barrels
 * ({@link Thing}). Both have the cellar itself ({@link Vault}), with what can be done to the one that is
 * chosen in it under that. What is in front of what is also on a page of its own ({@link LayerSettings}).
 */
final class CellarSettings {

    private static final int SIZES = 200, TURNS = 360;
    /** How big the cellar is there, so that everything under it is on the screen as well. */
    private static final float VAULT = 0.74f, SMALLER = 0.66f;

    private static WeakReference<CellarSettings> sStickers = new WeakReference<>(null);

    private final Context context;
    private final Settings.Pages pages;
    private final boolean stickers;
    private final Vault vault;
    private final TextView hint;
    private final LinearLayout tools;
    private SeekBar size, turn;
    private Button barrel, back, front, add, browse, reset;
    private LinearLayout kinds;
    /** Set while the page moves its own sliders. */
    private boolean following;

    /** @param chosen the one to begin with, or null */
    static void openStickers(Settings.Pages pages, int direction, Item chosen) {
        open(pages, direction, chosen, true);
    }

    static void openThings(Settings.Pages pages, int direction, Item chosen) {
        open(pages, direction, chosen, false);
    }

    static void open(Settings.Pages pages, int direction, Item chosen, boolean stickers) {
        pages.open(stickers ? "Stickers" : "Jars and barrels", direction, () -> Settings.openMessages(pages, -1),
                (context, column) -> new CellarSettings(context, column, pages, chosen, stickers));
    }

    /** New ones came from the gallery. */
    static void onAdded() {
        CellarSettings page = sStickers.get();
        if (page == null) return;
        int all = Stickers.all().size();
        page.vault.redraw();
        page.vault.choose(all == 0 ? null : Stickers.all().get(all - 1));
    }

    private CellarSettings(Context context, LinearLayout column, Settings.Pages pages, Item chosen, boolean stickers) {
        this.context = context;
        this.pages = pages;
        this.stickers = stickers;
        vault = new Vault(context, one -> one instanceof Sticker == stickers, !stickers, true, stickers ? VAULT : SMALLER, this::follow);
        // As long as the page is there, so is this.
        vault.setTag(this);
        if (stickers) sStickers = new WeakReference<>(this);
        column.addView(vault, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        hint = new TextView(context);
        hint.setText(isBuilt() ? "Drag to move or into a barrel, pinch to resize" : "Drag to move, pinch to resize");
        Settings.body(hint);
        hint.setGravity(Gravity.CENTER_HORIZONTAL);
        // On the last of the floor, which is hardly there. From here on all of it is close together, so
        // that the page is no longer than most screens.
        column.addView(hint, below(-32));
        tools = new LinearLayout(context);
        tools.setOrientation(LinearLayout.VERTICAL);
        column.addView(tools, below(-8));
        buildTools();
        if (stickers) buildSources(column);
        else buildKinds(column);
        vault.choose(chosen);
    }

    private LinearLayout.LayoutParams below(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topDp < 0 ? -Settings.dp(context, -topDp) : Settings.dp(context, topDp);
        return lp;
    }

    /** Jars and barrels are only changed with the cellar around them, stickers also without one. */
    private boolean isBuilt() {
        return !stickers || Config.isCellarShown();
    }

    // --- What can be done with the chosen one ------------------------------------------------------

    private void buildTools() {
        LinearLayout sliders = new LinearLayout(context);
        tools.addView(sliders);
        size = slider(ThemeSettings.half(context, sliders), "Size", SIZES,
                one -> one.resize(one.lowest() + (one.highest() - one.lowest()) * size.getProgress() / SIZES));
        turn = slider(ThemeSettings.half(context, sliders), "Turn", TURNS, one -> one.turnTo(turn.getProgress() - TURNS / 2f));
        LinearLayout actions = row(-8), layers = stickers ? row(-6) : actions;
        if (stickers) {
            action(actions, "Soft edge", () -> withCopy(one -> StickerBrush.open(pages, one)));
            action(actions, "Crop", () -> withCopy(one -> StickerCrop.open(pages, one)));
            action(actions, "Mirror", () -> {
                vault.chosen().mirrored = !vault.chosen().mirrored;
                vault.keep();
            });
        }
        barrel = action(layers, "In barrel", () -> {
            Item one = vault.chosen();
            CellarArt art = vault.art();
            if (art == null) return;
            if (one.in == 0) art.putIn(one);
            else art.takeOut(one);
            vault.redraw();
            vault.keep();
        });
        // There are none to be seen.
        if (!isBuilt()) barrel.setVisibility(View.GONE);
        action(actions, "Remove", () -> {
            Item one = vault.chosen();
            vault.choose(null);
            if (one instanceof Sticker) Stickers.remove(context, (Sticker) one);
            else Cellar.remove((Thing) one);
            vault.redraw();
            vault.keep();
        });
        if (!stickers) layers = row(-6);
        back = action(layers, "Backward", () -> step(false));
        front = action(layers, "Forward", () -> step(true));
        action(layers, "Layers", () -> LayerSettings.open(pages, vault.chosen(), stickers));
    }

    /** Open a page that needs the picture as it was, which the first stickers were kept without. */
    private void withCopy(Consumer<Sticker> open) {
        Sticker one = (Sticker) vault.chosen();
        if (Stickers.source(context, one).exists()) open.accept(one);
        else Toast.makeText(context, "Add this one again to change it", Toast.LENGTH_SHORT).show();
    }

    private LinearLayout row(int topDp) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        tools.addView(row, below(topDp));
        return row;
    }

    private Button action(LinearLayout row, String name, Runnable run) {
        Button button = Settings.plainButton(context, name, Settings.ON_SURFACE_VARIANT, 18f);
        button.setOnClickListener(v -> {
            if (vault.chosen() != null) run.run();
        });
        row.addView(button);
        return button;
    }

    /** The next one it is behind, or in front of. Those beside it do not count, or nothing would seem to happen. */
    private Item neighbour(boolean front) {
        CellarArt art = vault.art();
        Item one = vault.chosen();
        return art == null || one == null ? null : Cellar.next(one, front, other -> art.touch(one, other));
    }

    private void step(boolean front) {
        Item other = neighbour(front);
        if (other == null) return;
        Cellar.put(vault.chosen(), other, front);
        vault.keep();
    }

    private SeekBar slider(LinearLayout column, String name, int steps, Consumer<Item> change) {
        SeekBar bar = ThemeSettings.bar(context, column, name, steps);
        ((ThemeSettings.Track) bar.getProgressDrawable()).show(new int[]{Settings.OUTLINE_VARIANT, Settings.OUTLINE_VARIANT});
        ((ThemeSettings.Knob) bar.getThumb()).show(Settings.PRIMARY);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean held;

            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (following || vault == null || vault.chosen() == null) return;
                change.accept(vault.chosen());
                // Otherwise it was moved by keys or a screen reader.
                if (held) vault.invalidate();
                else vault.keep();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                held = true;
                vault.hold();
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                held = false;
                vault.drop();
            }
        });
        return bar;
    }

    // --- New ones ------------------------------------------------------------------------------------

    private void buildSources(LinearLayout column) {
        add = Settings.makeButton(context, "Add from gallery", Settings.PRIMARY, Settings.ON_PRIMARY, true);
        add.setOnClickListener(v -> StickerPicker.open(context, false));
        LinearLayout sources = new LinearLayout(context);
        sources.setGravity(Gravity.CENTER_VERTICAL);
        sources.addView(add, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
        browse = Settings.plainButton(context, "Add from files", Settings.ON_SURFACE_VARIANT, 18f);
        browse.setOnClickListener(v -> StickerPicker.open(context, true));
        sources.addView(browse, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        column.addView(sources, Settings.stackedButtonParams(context, 6));
    }

    private void buildKinds(LinearLayout column) {
        Settings.addSectionLabel(context, column, "Add");
        kinds = new LinearLayout(context);
        column.addView(kinds, below(0));
        for (int kind = Thing.JAR; kind <= Thing.BARREL; kind++) {
            int which = kind;
            LinearLayout one = new LinearLayout(context);
            one.setOrientation(LinearLayout.VERTICAL);
            one.setGravity(Gravity.CENTER_HORIZONTAL);
            one.setPadding(0, Settings.dp(context, 6), 0, Settings.dp(context, 6));
            one.addView(new Glimpse(context, Thing.of(kind, kind)), new LinearLayout.LayoutParams(Settings.dp(context, 56), Settings.dp(context, 48)));
            TextView name = new TextView(context);
            name.setText(Thing.name(kind));
            Settings.body(name);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            name.setGravity(Gravity.CENTER_HORIZONTAL);
            one.addView(name);
            one.setContentDescription("Add " + Thing.name(kind).toLowerCase(java.util.Locale.ROOT));
            one.setOnClickListener(v -> addThing(which));
            Press.on(one);
            kinds.addView(one, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        reset = Settings.plainButton(context, "Reset", Settings.ON_SURFACE_VARIANT, 18f);
        reset.setOnClickListener(v -> Settings.showConfirm(context, "Reset jars and barrels?", "Two barrels, and a jar for each quiet chat. Stickers stay.",
                "Reset", Settings.PRIMARY, Settings.ON_PRIMARY, () -> {
                    vault.choose(null);
                    Cellar.reset();
                    vault.redraw();
                }));
        LinearLayout last = new LinearLayout(context), light = new LinearLayout(context);
        last.setGravity(Gravity.CENTER_VERTICAL);
        light.setOrientation(LinearLayout.VERTICAL);
        Settings.addSwitch(context, light, "Lantern", null, "Lantern", Cellar.isLit(), on -> {
            Cellar.light(on);
            vault.redraw();
        });
        Settings.sealGroup(context, light);
        last.addView(light, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        last.addView(reset, lp);
        column.addView(last, below(-4));
    }

    private void addThing(int kind) {
        CellarArt art = vault.art();
        Thing made = art == null ? null : Cellar.add(kind);
        if (made == null) return;
        art.findPlace(made);
        vault.redraw();
        vault.keep();
        vault.choose(made);
    }

    // --- Showing how it is ---------------------------------------------------------------------------

    /** Show what is there for the one that is chosen now. */
    private void follow() {
        // Not there yet: the first one is chosen once all of it is.
        if (vault == null || add == null && kinds == null) return;
        Item one = vault.chosen();
        int all = stickers ? Stickers.all().size() : Cellar.things().size();
        hint.setVisibility(all == 0 ? View.GONE : View.VISIBLE);
        tools.setVisibility(one == null ? View.GONE : View.VISIBLE);
        if (stickers) {
            Settings.setAvailable(add, all < Stickers.MOST);
            Settings.setAvailable(browse, all < Stickers.MOST);
        } else {
            for (int i = 0; i < kinds.getChildCount(); i++) Settings.setAvailable(kinds.getChildAt(i), all < Cellar.MOST);
            reset.setVisibility(Cellar.isOwn() ? View.VISIBLE : View.INVISIBLE);
        }
        if (one == null) return;
        following = true;
        size.setProgress(Math.round((one.size - one.lowest()) / (one.highest() - one.lowest()) * SIZES));
        turn.setProgress(Math.round(one.turn + TURNS / 2f));
        following = false;
        barrel.setText(one.in == 0 ? "In barrel" : "Take out");
        boolean fits = !(one instanceof Thing) || !((Thing) one).isBarrel();
        Settings.setAvailable(barrel, one.in != 0 || fits && !Cellar.barrels().isEmpty());
        Settings.setAvailable(back, neighbour(false) != null);
        Settings.setAvailable(front, neighbour(true) != null);
    }
}
