package javax.microedition.lcdui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises real Image/Graphics against the bounded host raster fake in run-render-scale-tests.py. */
public final class RenderScaleImageTest {
	private static int checks;
	private static void check(boolean condition) {
		checks++;
		if (!condition) throw new AssertionError("check " + checks);
	}
	public static void main(String[] args) throws Exception {
		TextureResources.setRenderScale(1);
		Image target = Image.createImage(8, 6, 0);
		Graphics cached = target.getGraphics();
		cached.setColor(0x123456);
		cached.setClip(1, 1, 6, 4);
		cached.translate(1, 0);
		int cx = cached.getClipX(), cy = cached.getClipY(), cw = cached.getClipWidth(), ch = cached.getClipHeight();
		TextureResources.setRenderScale(4);
		cached.fillRect(1, 1, 1, 1);
		check(target.getWidth() == 8 && target.getHeight() == 6);
		check(target.getPixelsPerUnit() == 4);
		check(target.getRenderBitmap().getWidth() == 32 && target.getRenderBitmap().getHeight() == 24);
		check(cached.getTranslateX() == 1 && cached.getTranslateY() == 0);
		check(cached.getClipX() == cx && cached.getClipY() == cy && cached.getClipWidth() == cw && cached.getClipHeight() == ch);
		check(target.getRenderBitmap().pixel(8, 4) == 0xff123456);
		cached.drawString("A", 1, 1, 0);
		check(Canvas.lastTextScale == 4f);
		int[] rgb = new int[48];
		target.getRGB(rgb, 0, 8, 0, 0, 8, 6);
		check(target.getPixelsPerUnit() == 4 && rgb[10] == 0xff123456);
		Image immutable = Image.createImage(target);
		TextureResources.setRenderScale(2);
		cached.fillRect(2, 1, 1, 1);
		check(target.getPixelsPerUnit() == 2 && immutable.getPixelsPerUnit() == 4);
		check(target.getWidth() == 8 && target.getHeight() == 6);
		Image dest = Image.createImage(8, 6, 0);
		immutable.copyTo(dest);
		check(dest.getPixelsPerUnit() == 2 && dest.getRenderScaleFallbackReason() == null);
		check(dest.getRenderBitmap().pixel(4, 2) == 0xff123456);
		Image cropped = Image.createImage(immutable, 2, 1, 1, 1, 0);
		check(cropped.getWidth() == 1 && cropped.getHeight() == 1 && cropped.getRenderBitmap().getWidth() == 4);
		Graphics cachedDest = dest.getGraphics();
		TextureResources.setRenderScale(4);
		cachedDest.drawImage(immutable, 0, 0, 0);
		check(dest.getPixelsPerUnit() == 4 && dest.getRenderBitmap().getWidth() == 32);
		TextureResources.setRenderScale(2);
		cachedDest.drawRegion(immutable, 0, 0, 1, 1, 0, 0, 0, 0);
		check(dest.getPixelsPerUnit() == 2 && dest.getRenderBitmap().getWidth() == 16);

		cached.reset(0, 0, 8, 6);
		check(cached.getTranslateX() == 0 && cached.getTranslateY() == 0);
		check(cached.getClipX() == 0 && cached.getClipWidth() == 8);
		Bitmap legacy = cached.getBitmap();
		check(legacy.getWidth() == 8 && legacy.getHeight() == 6);
		TextureResources.setRenderScale(3);
		cached.fillRect(0, 0, 1, 1);
		check(target.getPixelsPerUnit() == 1 && target.getRenderBitmap() == legacy);
		check("legacy-bitmap-access".equals(cached.getRenderScaleFallbackReason()));

		TextureResources.setRenderScale(4);
		Image nativeTargetImage = Image.createImage(5, 3, 0);
		Graphics nativeTargetGraphics = nativeTargetImage.getGraphics();
		Graphics.NativeRenderTarget nativeTarget = nativeTargetGraphics.beginNativeRenderTarget();
		check(nativeTarget.width == 5 && nativeTarget.height == 3 && nativeTarget.pixelsPerUnit == 4);
		check(nativeTarget.bitmap.getWidth() == 20 && nativeTarget.bitmap.getHeight() == 12);
		check(nativeTarget.canvas.getWidth() == 20 && nativeTarget.canvas.getHeight() == 12);
		TextureResources.setRenderScale(2);
		nativeTargetGraphics.fillRect(0, 0, 1, 1);
		check(nativeTargetImage.getPixelsPerUnit() == 4); // active target dimensions stay pinned
		try { nativeTargetGraphics.getBitmap(); throw new AssertionError("native target cannot expose legacy bitmap"); }
		catch (IllegalStateException expected) { checks++; }
		nativeTarget.close();
		check(nativeTargetImage.getPixelsPerUnit() == 2); // pending request applies after release

		TextureResources.setRenderScale(3);
		Image mixed = Image.createImage(8, 6);
		mixed.getGraphics().drawImage(target, 0, 0, 0);
		check(mixed.getPixelsPerUnit() == 3 && "legacy-source-1x".equals(mixed.getRenderScaleFallbackReason()));

		Image rawCanvas = Image.createImage(3, 5);
		check(rawCanvas.getGraphics().getCanvas().getWidth() == 3);
		check(rawCanvas.getPixelsPerUnit() == 1);
		Image live = Image.createImage(8, 6);
		Graphics one = live.getGraphics(), two = live.getGraphics();
		AtomicReference<Throwable> error = new AtomicReference<>();
		Thread toggler = new Thread(() -> {
			try { for (int i = 0; i < 200; i++) TextureResources.setRenderScale(1 + i % 4); }
			catch (Throwable e) { error.set(e); }
		});
		Thread drawer = new Thread(() -> {
			try { for (int i = 0; i < 200; i++) { one.fillRect(0, 0, 1, 1); two.drawString("A", 0, 0, 0); } }
			catch (Throwable e) { error.set(e); }
		});
		toggler.start(); drawer.start(); toggler.join(); drawer.join();
		check(error.get() == null);
		TextureResources.setRenderScale(4);
		one.fillRect(0, 0, 1, 1);
		check(live.getPixelsPerUnit() == 4 && live.getRenderBitmap().getWidth() == 32);
		live.setSize(10, 7);
		check(live.getWidth() == 10 && live.getHeight() == 7 && live.getRenderBitmap().getWidth() == 40);
		check(two.getClipWidth() == 10 && two.getClipHeight() == 7);
		TextureResources.setRenderScale(1);
		Image limited = Image.createImage(4, 4);
		Bitmap.maxAllocationPixels = 64;
		TextureResources.setRenderScale(4);
		check(limited.getPixelsPerUnit() == 2);
		check("allocation-failed".equals(limited.getRenderScaleFallbackReason()));
		Bitmap.maxAllocationPixels = 16;
		Image initialLimit = Image.createImage(4, 4);
		check(initialLimit.getPixelsPerUnit() == 1);
		initialLimit.setSize(5, 3);
		check(initialLimit.getPixelsPerUnit() == 1 && initialLimit.getWidth() == 5);
		Bitmap.maxAllocationPixels = Integer.MAX_VALUE;
		TextureResources.setRenderScale(3);
		check(limited.getPixelsPerUnit() == 3 && limited.getRenderScaleFallbackReason() == null);

		for (int scale = 1; scale <= 4; scale++) {
			TextureResources.setRenderScale(scale);
			Canvas.preserveBitmapClip = true;
			Image rebound = Image.createImage(6, 4, 0);
			Graphics reboundGraphics = rebound.getGraphics();
			reboundGraphics.setClip(20, 20, 1, 1);
			reboundGraphics.reset(0, 0, 6, 4);
			reboundGraphics.setColor(0x123456);
			reboundGraphics.fillRect(0, 0, 6, 4);
			check(rebound.getRenderBitmap().pixel(0, 0) == 0xff123456);
			check(rebound.getRenderBitmap().pixel(6 * scale - 1, 4 * scale - 1) == 0xff123456);
			Canvas.preserveBitmapClip = false;

			Image clipped = Image.createImage(6, 4, 0);
			Graphics clippedGraphics = clipped.getGraphics();
			clippedGraphics.clipRect(20, 20, 1, 1);
			check(clippedGraphics.getClipWidth() == 0 && clippedGraphics.getClipHeight() == 0);
			TextureResources.setRenderScale(scale == 4 ? 1 : scale + 1);
			clippedGraphics.setColor(0xff0000);
			clippedGraphics.fillRect(0, 0, 6, 4);
			check(clipped.getRenderBitmap().pixel(0, 0) == 0);

			TextureResources.setRenderScale(scale);
			Image frame = Image.createImage(6, 4);
			Graphics frameGraphics = frame.getSingleGraphics();
			frameGraphics.reset(0, 0, 6, 4);
			frameGraphics.setColor(0x345678);
			frameGraphics.fillRect(0, 0, 6, 4);
			Image frameCopy = Image.createImage(6, 4);
			frame.copyTo(frameCopy);
			Bitmap screen = Bitmap.createBitmap(12, 8, Bitmap.Config.ARGB_8888);
			frameCopy.drawTo(new Canvas(screen), new android.graphics.RectF(0, 0, 12, 8), null);
			check(screen.pixel(0, 0) == 0xff345678 && screen.pixel(11, 7) == 0xff345678);
			check(frame.getPixelsPerUnit() == scale && frameCopy.getPixelsPerUnit() == scale);

			Image translated = Image.createImage(6, 4, 0);
			Graphics translatedGraphics = translated.getGraphics();
			translatedGraphics.translate(1, 1);
			translatedGraphics.setColor(0xabcdef);
			translatedGraphics.fillRect(0, 0, 1, 1);
			translatedGraphics.copyArea(0, 0, 1, 1, 2, 0, 0);
			check(translated.getRenderBitmap().pixel(3 * scale, scale) == 0xffabcdef);
		}

		System.out.println("RenderScaleImageTest: " + checks + " checks passed (host raster fake, no Android/GPU)");
	}
}
