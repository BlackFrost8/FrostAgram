package com.frostagram.extension;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Picks a colour: from a few, with sliders, or by its code. On the Theme page it is the theme's
 * ({@link Tint}), and the lantern over them, with everything else on the page, shows it at once.
 * An element's own one ({@link ToneSettings}) is picked the same way.
 */
final class ThemeSettings {

    private static final int PER_ROW = 6, HUES = 360, SHADES = 200, PARTS = 100;
    private static final double DIM = 0.08;

    /** What the colour is for. */
    interface Subject {
        int color();

        /** How light it can be, at least and at most. */
        double least();

        double most();

        /** This colour, or the closest it can have. */
        int fit(int color);

        /** Show it in that. One of the colours at the top is for all there is, a slider or the code only for the subject itself. */
        void show(int color, boolean all);

        /** Something else about the page shows the colour: it is another one now. */
        void repaint();

        /** Whether it can be a grey as well. */
        boolean hasGreys();
    }

    private static final class Theme implements Subject {
        final Lantern lantern;
        CellarSwitch vibrancy, icon;
        Presets presets;

        Theme(Lantern lantern) {
            this.lantern = lantern;
        }

        @Override public int color() { return Tint.color(); }
        @Override public double least() { return Shade.READABLE; }
        @Override public double most() { return 1; }
        @Override public int fit(int color) { return Shade.readable(color); }
        @Override public void show(int color, boolean all) { Tint.show(fit(color), all); }

        @Override
        public void repaint() {
            lantern.repaint();
            // Not there yet the first time.
            if (vibrancy == null || presets == null) return;
            presets.follow();
            for (CellarSwitch one : new CellarSwitch[]{vibrancy, icon}) {
                if (one == null) continue;
                one.repaint();
                Settings.nameOf(one).setTextColor(Settings.ON_SURFACE);
            }
        }

        @Override public boolean hasGreys() { return false; }
    }

    static final String[] NAMES = {"Cyan", "Blue", "Violet", "Orchid", "Pink", "Red",
            "Orange", "Amber", "Lime", "Green", "Mint", "White"};
    static final int[] COLORS = {Shade.CYAN, 0xFF5B9BFF, 0xFFA082FF, 0xFFDC7BFF, 0xFFFF7AB8, 0xFFFF5F5F,
            0xFFFF9447, 0xFFFFCB45, 0xFFB9F13C, 0xFF45E37B, 0xFF8FF5D0, 0xFFFFFFFF};

    private final Context context;
    private final Runnable around;
    private final Subject subject;
    private final EditText code;
    private final List<TextView> labels = new ArrayList<>();
    private final List<Spot> spots = new ArrayList<>();
    private SeekBar hues, parts, shades;
    private float hue, part = 1f, shade;
    /** Set while the page changes itself, which is nobody's choice. */
    private boolean following;

    static void open(Settings.Pages pages, int direction) {
        pages.open("Theme", direction, () -> pages.showOverview(true), (context, column) -> {
            Lantern lantern = new Lantern(context, true);
            column.addView(lantern, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Settings.dp(context, Lantern.HEIGHT_DP)));
            Theme theme = new Theme(lantern);
            ThemeSettings picker = new ThemeSettings(context, column, theme, pages.recolor, -28);
            LinearLayout look = new LinearLayout(context);
            look.setOrientation(LinearLayout.VERTICAL);
            theme.vibrancy = Settings.addSwitch(context, look, "Vibrancy", null, "Vibrancy", Tint.isVivid(), on -> {
                // Switched by a preset, which has done it already.
                if (on == Tint.isVivid()) return;
                Tint.vivid(on);
                picker.follow(false);
                pages.recolor.run();
            });
            theme.icon = iconSwitch(context, look);
            Settings.sealGroup(context, look);
            LinearLayout.LayoutParams lookLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lookLp.topMargin = Settings.dp(context, 10);
            column.addView(look, lookLp);
            theme.presets = new Presets(context, column, () -> {
                picker.follow(true);
                theme.vibrancy.setChecked(Tint.isVivid());
                pages.recolor.run();
            });
            // Next to the page's name, where it is on the screen however many presets there are.
            pages.corner("Advanced", () -> ToneSettings.open(pages, 1));
        });
    }

    /** For who would rather not have the icon in their colour. Null if there is no other. */
    static CellarSwitch iconSwitch(Context context, LinearLayout parent) {
        return !AppIcon.isAvailable() ? null : Settings.addSwitch(context, parent, "Instagram icon", null, "Instagram icon",
                AppIcon.isInstagrams(), AppIcon::setInstagrams);
    }

    /** The colours that were kept, each with a tap to have them back, and the button that keeps those of now. */
    private static final class Presets {
        private static final String KEY = "theme_presets";
        private final Context context;
        private final Runnable onTake;
        private final TextView label;
        private final LinearLayout rows;
        private final Button keep;
        private final List<Preset> all = Preset.read(Config.getString(KEY, ""));
        private final List<Spot> spots = new ArrayList<>();

        Presets(Context context, LinearLayout column, Runnable onTake) {
            this.context = context;
            this.onTake = onTake;
            LinearLayout top = new LinearLayout(context);
            top.setGravity(Gravity.BOTTOM);
            Settings.addSectionLabel(context, top, "Presets");
            label = (TextView) top.getChildAt(0);
            label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            column.addView(top);
            rows = new LinearLayout(context);
            rows.setOrientation(LinearLayout.VERTICAL);
            column.addView(rows);
            keep = Settings.plainButton(context, "", Settings.ON_SURFACE_VARIANT, 17f);
            keep.setOnClickListener(v -> {
                int at = Preset.find(all, Tint.now());
                if (at >= 0) all.remove(at);
                else if (all.size() < Preset.MOST) all.add(Tint.now());
                Config.putString(KEY, Preset.write(all));
                fill();
            });
            top.addView(keep);
            fill();
        }

        private void fill() {
            rows.removeAllViews();
            spots.clear();
            for (int i = 0; i < all.size(); i += PER_ROW) {
                LinearLayout row = new LinearLayout(context);
                for (int j = i; j < i + PER_ROW; j++) {
                    View cell = new View(context);
                    if (j < all.size()) {
                        Preset one = all.get(j);
                        Spot spot = new Spot(context, one.color);
                        spot.others = one.colors();
                        spot.setContentDescription("Preset " + (j + 1));
                        spot.setOnClickListener(v -> {
                            Tint.take(one);
                            onTake.run();
                        });
                        spots.add(spot);
                        cell = spot;
                    }
                    row.addView(cell, new LinearLayout.LayoutParams(0, Settings.dp(context, 54), 1f));
                }
                rows.addView(row);
            }
            follow();
        }

        /** Which of them is the one there is now, if any: that one can be taken out again. */
        void follow() {
            int at = Preset.find(all, Tint.now());
            for (int i = 0; i < spots.size(); i++) spots.get(i).mark(i == at);
            label.setTextColor(Settings.TITLE);
            keep.setTextColor(Settings.ON_SURFACE_VARIANT);
            keep.setText(at >= 0 ? "Remove this one" : "Save these colors");
            Settings.setAvailable(keep, at >= 0 || all.size() < Preset.MOST);
        }
    }

    /** @param around gives the page's name and buttons their new colour */
    ThemeSettings(Context context, LinearLayout column, Subject subject, Runnable around, int overDp) {
        this.context = context;
        this.around = around;
        this.subject = subject;
        code = code();
        // Takes the focus, so that the cursor only shows once the code is touched.
        LinearLayout holder = new LinearLayout(context);
        holder.setGravity(Gravity.CENTER);
        holder.setFocusableInTouchMode(true);
        holder.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        holder.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            private boolean typing;

            /** Closed without its own "done", such as with Back, the keyboard leaves the code as well. */
            @Override
            public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                boolean before = typing;
                typing = Build.VERSION.SDK_INT >= 30 && insets.isVisible(WindowInsets.Type.ime());
                if (before && !typing) view.post(ThemeSettings.this::leaveCode);
                return insets;
            }
        });
        holder.addView(code, new LinearLayout.LayoutParams(Settings.dp(context, 160), Settings.dp(context, 48)));
        LinearLayout.LayoutParams holderLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        holderLp.topMargin = overDp < 0 ? -Settings.dp(context, -overDp) : Settings.dp(context, overDp);
        column.addView(holder, holderLp);

        for (int i = 0; i < COLORS.length; i += PER_ROW) {
            LinearLayout row = new LinearLayout(context);
            for (int j = i; j < i + PER_ROW; j++) {
                // Next to white, for what may be black.
                boolean black = j == COLORS.length - 2 && subject.least() == 0 && subject.most() == 1;
                Spot spot = new Spot(context, black ? 0xFF000000 : subject.fit(COLORS[j]));
                spot.setContentDescription(black ? "Black" : NAMES[j]);
                spot.setOnClickListener(v -> {
                    choose(spot.color, true, true);
                    Tint.save();
                });
                spots.add(spot);
                row.addView(spot, new LinearLayout.LayoutParams(0, Settings.dp(context, 54), 1f));
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i == 0) rowLp.topMargin = Settings.dp(context, 6);
            column.addView(row, rowLp);
        }
        hues = slider(column, "Color", HUES);
        if (subject.hasGreys()) {
            LinearLayout both = new LinearLayout(context);
            column.addView(both);
            parts = slider(half(context, both), "Strength", PARTS);
            shades = slider(half(context, both), "Shade", SHADES);
        } else {
            shades = slider(column, "Shade", SHADES);
        }
        hue = Shade.hue(Tint.color());
        follow(true);
    }

    // --- Choosing -----------------------------------------------------------------------------

    /** Take this colour, wherever it came from. */
    private void choose(int color, boolean moveSliders, boolean all) {
        subject.show(color, all);
        follow(moveSliders);
        around.run();
    }

    private void slid() {
        hue = hues.getProgress() % 360;
        shade = shades.getProgress() / (float) SHADES;
        if (parts != null) part = parts.getProgress() / (float) PARTS;
        choose(Shade.at(hue, part, shade, subject.least(), subject.most()), false, false);
    }

    /** Show the colour everywhere on the page. */
    void follow(boolean moveSliders) {
        int color = subject.color();
        following = true;
        if (moveSliders) {
            // White has no hue of its own, and black no strength either: the sliders stay where they were.
            if (Shade.strength(color) > 0f) hue = Shade.hue(color);
            shade = Shade.shade(color, subject.least(), subject.most());
            if (parts != null) {
                if ((color & 0xFFFFFF) != 0) part = Shade.part(color);
                parts.setProgress(Math.round(part * PARTS));
            }
            hues.setProgress(Math.round(hue));
            shades.setProgress(Math.round(shade * SHADES));
        }
        if (!code.hasFocus()) code.setText(Shade.code(color));
        following = false;
        code.setTextColor(Settings.ON_SURFACE_VARIANT);
        code.setHighlightColor(Settings.RIPPLE);
        for (TextView label : labels) label.setTextColor(Settings.TITLE);
        for (Spot spot : spots) spot.follow(color);
        int[] all = new int[13], deep = new int[9];
        double least = subject.least(), most = subject.most();
        // Hues darker than this could not be told from the page or from each other: they are shown lighter.
        boolean dim = Shade.luminance(color) < DIM;
        float shown = dim ? 0f : shade;
        double low = dim ? DIM : least, high = dim ? 1 : most;
        for (int i = 0; i < all.length; i++) all[i] = Shade.at(i * 30 % 360, part, shown, low, high);
        for (int i = 0; i < deep.length; i++) deep[i] = Shade.at(hue, part, i / (deep.length - 1f), least, most);
        ((Track) hues.getProgressDrawable()).show(all);
        ((Track) shades.getProgressDrawable()).show(deep);
        ((Knob) hues.getThumb()).show(color);
        ((Knob) shades.getThumb()).show(color);
        if (parts != null) {
            ((Track) parts.getProgressDrawable()).show(new int[]{Shade.at(hue, 0f, shown, low, high), Shade.at(hue, 1f, shown, low, high)});
            ((Knob) parts.getThumb()).show(color);
        }
        subject.repaint();
    }

    // --- Its parts ------------------------------------------------------------------------------

    private SeekBar slider(LinearLayout column, String name, int steps) {
        int before = column.getChildCount();
        SeekBar slider = bar(context, column, name, steps);
        labels.add((TextView) column.getChildAt(before));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean held;

            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (following || hues == null || shades == null) return;
                slid();
                // Moved by keys or a screen reader.
                if (!held) Tint.save();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                held = true;
                leaveCode();
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                held = false;
                Tint.save();
            }
        });
        return slider;
    }

    /** Half of a row, for one of two sliders side by side. */
    static LinearLayout half(Context context, LinearLayout row) {
        LinearLayout half = new LinearLayout(context);
        half.setOrientation(LinearLayout.VERTICAL);
        row.addView(half, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return half;
    }

    /** A slider with its name over it. What it slides on and what is held are {@link Track} and {@link Knob}. */
    static SeekBar bar(Context context, LinearLayout column, String name, int steps) {
        Settings.addSectionLabel(context, column, name);
        SeekBar slider = new SeekBar(context);
        slider.setContentDescription(name);
        slider.setMax(steps);
        slider.setSplitTrack(false);
        slider.setBackground(null);
        slider.setProgressDrawable(new Track(context));
        slider.setThumb(new Knob(context));
        int side = Settings.dp(context, 24);
        slider.setPadding(side, 0, side, 0);
        column.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Settings.dp(context, 48)));
        return slider;
    }

    /** Its code, which can be typed over. */
    private EditText code() {
        EditText field = new EditText(context);
        field.setBackground(null);
        field.setPadding(0, 0, 0, 0);
        field.setGravity(Gravity.CENTER);
        field.setSingleLine(true);
        field.setSelectAllOnFocus(true);
        // Like a password that can be seen: no suggestions, and letter by letter.
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setFilters(new InputFilter[]{(source, start, end, dest, from, to) -> {
            String typed = source.subSequence(start, end).toString(), kept = typed.toLowerCase(Locale.ROOT).replaceAll("[^#0-9a-f]", "");
            return kept.equals(typed) ? null : kept;
        }, new InputFilter.LengthFilter(7)});
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        field.setTypeface(Settings.typeface(context, Settings.MEDIUM));
        field.setLetterSpacing(0.06f);
        field.setContentDescription("Color code");
        if (Build.VERSION.SDK_INT >= 29) {
            GradientDrawable cursor = Settings.roundedRect(Settings.ON_SURFACE_VARIANT, 1f, context);
            cursor.setSize(Settings.dp(context, 2), 0);
            field.setTextCursorDrawable(cursor);
        }
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable text) {
                int color = following ? 0 : Shade.parse(text.toString());
                if (color == 0) return;
                choose(color, true, false);
                Tint.save();
            }
        });
        field.setOnEditorActionListener((view, action, event) -> {
            leaveCode();
            return true;
        });
        // Whatever was left there, it says what is shown again.
        field.setOnFocusChangeListener((view, focused) -> {
            if (focused) return;
            InputMethodManager keyboard = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(view.getWindowToken(), 0);
            follow(false);
        });
        return field;
    }

    private void leaveCode() {
        if (code.hasFocus()) ((View) code.getParent()).requestFocus();
    }

    /** One of the colours to pick from, or the one that an element has. */
    static final class Spot extends View {
        final int color;
        /** For a preset: the theme's colour, and those of single elements. */
        List<Integer> others;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean chosen;

        Spot(Context context, int color) {
            super(context);
            this.color = color;
            setClickable(true);
            setFocusable(true);
            Press.on(this);
        }

        /** What it is on takes the touches. */
        void onlyShows() {
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void follow(int now) {
            mark(now == color);
        }

        void mark(boolean next) {
            if (next == chosen) return;
            chosen = next;
            setSelected(next);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float density = getResources().getDisplayMetrics().density, x = getWidth() / 2f, y = getHeight() / 2f;
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(x, y, (chosen ? 12f : 15f) * density, paint);
            // The theme's keeps the left half, the others share the right one.
            for (int i = 1; others != null && i < others.size(); i++) {
                float radius = (chosen ? 12f : 15f) * density, part = 180f / (others.size() - 1);
                paint.setColor(others.get(i));
                canvas.drawArc(x - radius, y - radius, x + radius, y + radius, -90f + part * (i - 1), part, true, paint);
            }
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            if (Shade.luminance(color) < 0.03) {
                // Or it could not be told from the page.
                paint.setColor(Settings.OUTLINE_VARIANT);
                paint.setStrokeWidth(density);
                canvas.drawCircle(x, y, (chosen ? 12f : 15f) * density, paint);
            }
            if (!chosen && !isFocused()) return;
            paint.setStrokeWidth(2f * density);
            canvas.drawCircle(x, y, 18f * density, paint);
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.RadioButton");
            info.setCheckable(true);
            info.setChecked(chosen);
        }
    }

    /** What a slider slides on: all there is to pick from. */
    static final class Track extends Part {
        private static final float THICK_DP = 8f;
        private int[] colors = {0, 0};
        private int fitted;

        Track(Context context) {
            super(context);
        }

        void show(int[] next) {
            if (java.util.Arrays.equals(colors, next)) return;
            colors = next;
            fitted = 0;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            float half = THICK_DP * density / 2f, y = getBounds().exactCenterY();
            int left = getBounds().left, right = getBounds().right;
            if (right <= left) return;
            if (fitted != right - left) {
                fitted = right - left;
                paint.setShader(new LinearGradient(left, 0f, right, 0f, colors, null, Shader.TileMode.CLAMP));
            }
            canvas.drawRoundRect(left - half, y - half, right + half, y + half, half, half, paint);
        }
    }

    /** What is held: a lump of the colour, set off from the track by a dark edge. */
    static final class Knob extends Part {
        private static final int SIZE_DP = 28;
        private int color;

        Knob(Context context) {
            super(context);
        }

        void show(int next) {
            color = next;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            float x = getBounds().exactCenterX(), y = getBounds().exactCenterY(), radius = SIZE_DP * density / 2f;
            paint.setColor(Settings.SURFACE);
            canvas.drawCircle(x, y, radius, paint);
            paint.setColor(color);
            canvas.drawCircle(x, y, radius - 4f * density, paint);
            if (Shade.luminance(color) >= 0.03) return;
            // Or it could not be told from the page.
            paint.setColor(Settings.OUTLINE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * density);
            canvas.drawCircle(x, y, radius - 4f * density, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override public int getIntrinsicWidth() { return Math.round(SIZE_DP * density); }
        @Override public int getIntrinsicHeight() { return Math.round(SIZE_DP * density); }
    }

    /** Not to be tinted: Instagram's theme has its own idea of a slider. */
    private abstract static class Part extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float density;

        Part(Context context) {
            density = context.getResources().getDisplayMetrics().density;
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
