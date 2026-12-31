package com.frostagram.extension;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** One thing of the cellar by itself, as a small picture for a list or a button. */
final class Glimpse extends View {

    private final Item one;
    private final Wares wares = new Wares();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    Glimpse(Context context, Item one) {
        super(context);
        this.one = one;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float wide = getWidth(), high = getHeight();
        canvas.translate(wide / 2f, high / 2f);
        if (one instanceof Sticker) {
            Bitmap picture = Stickers.picture((Sticker) one);
            if (picture == null) return;
            float scale = Math.min(wide / picture.getWidth(), high / picture.getHeight()) / 2f;
            if (one.mirrored) canvas.scale(-1f, 1f);
            canvas.drawBitmap(CellarArt.inked(picture), null,
                    new RectF(-picture.getWidth() * scale, -picture.getHeight() * scale, picture.getWidth() * scale, picture.getHeight() * scale), paint);
            return;
        }
        Thing thing = (Thing) one;
        // As high as each is next to the others. The lines of one this small would be too thin otherwise.
        float dp = getResources().getDisplayMetrics().density, h = high / dp * (thing.isBarrel() ? 0.9f : Math.min(0.9f, 0.7f * thing.size / 21f));
        canvas.scale(dp, dp);
        if (thing.kind != Thing.JARS) {
            wares.draw(canvas, thing, h * thing.wide, h, Wares.WHOLE, 1);
            return;
        }
        int[] kinds = {Thing.BOTTLE, Thing.ROUND, Thing.JAR};
        for (int i = 0; i < kinds.length; i++) {
            Thing jar = Thing.of(i + 1, kinds[i]);
            float tall = high / dp * 0.5f * jar.size / 21f;
            canvas.save();
            canvas.translate((i - 1) * wide / dp * 0.32f, high / dp * 0.3f - tall / 2f);
            wares.draw(canvas, jar, tall * jar.wide, tall, Wares.WHOLE, 1);
            canvas.restore();
        }
    }
}
