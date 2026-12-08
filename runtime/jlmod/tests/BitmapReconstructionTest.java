package javax.microedition.lcdui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Production Image/Graphics and reconstruction pixel tests against the host raster fake. */
public final class BitmapReconstructionTest {
	private static int checks;
	private static void check(boolean value, String message) {
		checks++;
		if (!value) throw new AssertionError(message);
	}
	private static final int BLUE = 0xff123456, GOLD = 0xffedda47;
	private static int[] diagonal(int width, int height) {
		int[] pixels = new int[width * height];
		for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) pixels[y * width + x] = x >= y ? GOLD : BLUE;
		return pixels;
	}
	private static void equalsPixels(Bitmap bitmap, int[] expected, String name) {
		int[] actual = new int[bitmap.getWidth() * bitmap.getHeight()];
		bitmap.getPixels(actual, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
		check(Arrays.equals(actual, expected), name);
	}

	private static int[] nearest(int[] pixels, int width, int height, int factor) {
		int[] out = new int[width * height * factor * factor];
		for (int y=0;y<height*factor;y++) for(int x=0;x<width*factor;x++)
			out[y*width*factor+x]=pixels[y/factor*width+x/factor];
		return out;
	}
	private static int[] transformed(int[] pixels, int width, int height, int transform) {
		int outputWidth = (transform & 4) != 0 ? height : width;
		int[] output = new int[pixels.length];
		for (int y=0;y<height;y++) for(int x=0;x<width;x++) {
			int dx=x,dy=y;
			switch(transform) {
				case 1: dy=height-1-y; break;
				case 2: dx=width-1-x; break;
				case 3: dx=width-1-x;dy=height-1-y;break;
				case 4: dx=y;dy=x;break;
				case 5: dx=height-1-y;dy=x;break;
				case 6: dx=y;dy=width-1-x;break;
				case 7: dx=height-1-y;dy=width-1-x;break;
			}
			output[dy*outputWidth+dx]=pixels[y*width+x];
		}
		return output;
	}
	private static void comparison() throws java.io.IOException {
		int width=16,height=16,tile=192;
		int[] source=diagonal(width,height);
		for(int y=0;y<height;y++)for(int x=0;x<width;x++) {
			if(x>=9 && y>=8)source[y*width+x]=(x==12 || y==11)?0xffde3d53:0xff123456;
			if(x<6 && y>=10)source[y*width+x]=(Math.abs(x-3)+Math.abs(y-12)<=2)?0xff55d9b1:0xff123456;
		}
		byte[] rgba=new byte[tile*4*tile*4];
		for(int factor=1;factor<=4;factor++) {
			int[] rebuilt=factor==1?source:BitmapReconstruction.reconstruct(source,width,height,factor);
			for(int y=0;y<tile;y++)for(int x=0;x<tile;x++) {
				int color=rebuilt[(y*height*factor/tile)*width*factor+x*width*factor/tile];
				int i=(y*tile*4+(factor-1)*tile+x)*4;
				rgba[i]=(byte)(color>>16);rgba[i+1]=(byte)(color>>8);rgba[i+2]=(byte)color;rgba[i+3]=(byte)255;
			}
		}
		java.nio.file.Files.write(java.nio.file.Path.of("/tmp/nokia-hd-bitmap-comparison.rgba"),rgba);
	}

	public static void main(String[] args) throws Exception {
		int[] pixels = diagonal(8, 8);
		for (int factor = 2; factor <= 4; factor++) {
			int[] out = BitmapReconstruction.reconstruct(pixels, 8, 8, factor);
			check(out.length == 64 * factor * factor, "integer dimensions " + factor);
			int changed = 0;
			for (int y = 0; y < 8 * factor; y++) for (int x = 0; x < 8 * factor; x++) {
				int color = out[y * 8 * factor + x];
				check(color == BLUE || color == GOLD, "no invented colors/blur " + factor);
				if (color != pixels[y / factor * 8 + x / factor]) changed++;
			}
			check(changed > 0, "diagonal differs from nearest " + factor);
			int[] solid = new int[15]; Arrays.fill(solid, 0x80445566);
			int[] flat = BitmapReconstruction.reconstruct(solid, 5, 3, factor);
			for (int color : flat) check(color == 0x80445566, "flat and alpha preserved " + factor);
			int[] line = {BLUE, GOLD, BLUE, BLUE, GOLD, BLUE, BLUE, GOLD, BLUE};
			int[] straight = BitmapReconstruction.reconstruct(line, 3, 3, factor);
			for (int y = 0; y < 3 * factor; y++) for (int x = 0; x < 3 * factor; x++)
				check(straight[y * 3 * factor + x] == line[y / factor * 3 + x / factor], "straight edge unchanged");
			TextureResources.setRenderScale(factor);
			Image source = Image.createRGBImage(pixels, 8, 8, true);
			Image target = Image.createImage(8, 8, 0);
			Graphics graphics = target.getGraphics();
			graphics.drawImage(source, 0, 0, 0);
			equalsPixels(target.getRenderBitmap(), nearest(pixels,8,8,factor), "drawImage keeps original pixel blocks " + factor);
			check(source.getPixelsPerUnit() == 1, "asset logical backing unchanged");
			int[] original = new int[64]; source.getRGB(original, 0, 8, 0, 0, 8, 8);
			check(Arrays.equals(original, pixels), "MIDP getRGB unchanged");
			graphics.drawString("A", 0, 0, 0);
			check(Canvas.lastTextScale == factor, "native font scale retained");
		}

		// Sprite regions clamp all neighbors to their own rectangle, not adjacent atlas frames.
		TextureResources.setRenderScale(3);
		int[] atlasPixels = new int[8 * 4];
		for (int y = 0; y < 4; y++) for (int x = 0; x < 8; x++) atlasPixels[y * 8 + x] = x < 4 ? (x >= y ? GOLD : BLUE) : 0xffff00ff;
		Image atlas = Image.createRGBImage(atlasPixels, 8, 4, true);
		Image region = Image.createImage(4, 4, 0);
		region.getGraphics().drawRegion(atlas, 0, 0, 4, 4, 0, 0, 0, 0);
		equalsPixels(region.getRenderBitmap(), nearest(diagonal(4,4),4,4,3), "region isolates atlas neighbors");
		Image cropped = Image.createImage(atlas, 0, 0, 4, 4, 0);
		Image cropTarget = Image.createImage(4, 4, 0);
		cropTarget.getGraphics().drawImage(cropped, 0, 0, 0);
		equalsPixels(cropTarget.getRenderBitmap(), nearest(diagonal(4,4),4,4,3), "cropped image rebuild");
		Image clipped = Image.createImage(8, 6, 0);
		Graphics cg = clipped.getGraphics(); cg.translate(1,1); cg.setClip(1,0,2,4);
		cg.drawRegion(atlas,0,0,4,4,0,0,0,0);
		check(clipped.getRenderBitmap().pixel(3,3)==0 && clipped.getRenderBitmap().pixel(6,3)!=0, "logical clip and translation retained");

		int[] asymmetric = {BLUE,GOLD,BLUE,BLUE,BLUE, BLUE,GOLD,GOLD,BLUE,BLUE, BLUE,BLUE,GOLD,GOLD,BLUE};
		for(int factor=2;factor<=4;factor++) {
			TextureResources.setRenderScale(factor);
			Image sprite = Image.createRGBImage(asymmetric,5,3,true);
			for(int transform=0;transform<8;transform++) {
				int w=(transform&4)!=0?3:5,h=(transform&4)!=0?5:3;
				Image output=Image.createImage(w,h,0);
				output.getGraphics().drawRegion(sprite,0,0,5,3,transform,w,h,Graphics.RIGHT|Graphics.BOTTOM);
				int[] expected=transformed(nearest(asymmetric,5,3,factor),5*factor,3*factor,transform);
				equalsPixels(output.getRenderBitmap(),expected,"drawRegion orthogonal transform "+factor+"/"+transform);
				Image crop=Image.createImage(sprite,0,0,5,3,transform);
				Image cropOutput=Image.createImage(w,h,0);
				cropOutput.getGraphics().drawImage(crop,0,0,0);
				equalsPixels(cropOutput.getRenderBitmap(),expected,"createImage orthogonal transform "+factor+"/"+transform);
			}
		}
		int[] transparent={0,0,0,0, 0,0x80ee1122,0,0, 0,0x80ee1122,0x80ee1122,0, 0,0,0,0};
		for(int factor=2;factor<=4;factor++)for(int color:BitmapReconstruction.reconstruct(transparent,4,4,factor))
			check(color==0 || color==0x80ee1122,"alpha/color key uses source palette exactly");

		// Same physical source/region/factor reuses one output; generation invalidates external writes.
		BitmapReconstruction.clear();
		Bitmap nativeBitmap = Bitmap.createBitmap(pixels, 8, 8, Bitmap.Config.ARGB_8888);
		Rect full = new Rect(0,0,8,8);
		Bitmap one = BitmapReconstruction.region(nativeBitmap, full, 2);
		check(one == BitmapReconstruction.region(nativeBitmap, full, 2), "stable cache hit");
		nativeBitmap.setPixel(0,0,BLUE);
		Bitmap two = BitmapReconstruction.region(nativeBitmap, full, 2);
		check(one != two && BitmapReconstruction.cachedEntries()==1, "generation invalidation");
		check(BitmapReconstruction.region(nativeBitmap, new Rect(4,0,8,4),2) != two, "source region key");
		check(BitmapReconstruction.region(nativeBitmap, full,3) != two, "factor key");
		BitmapReconstruction.clear();
		for (int n=0;n<140;n++) BitmapReconstruction.region(Bitmap.createBitmap(pixels,8,8,Bitmap.Config.ARGB_8888),full,2);
		check(BitmapReconstruction.cachedEntries() <= BitmapReconstruction.MAX_ENTRIES, "cache entry cap");
		check(BitmapReconstruction.cachedPixels() <= BitmapReconstruction.MAX_CACHED_PIXELS, "cache pixel cap");
		BitmapReconstruction.clear();
		Bitmap.maxAllocationPixels = 64;
		check(BitmapReconstruction.region(nativeBitmap,full,4)==null,"OOM safe fallback");
		Bitmap.maxAllocationPixels = Integer.MAX_VALUE;
		check(BitmapReconstruction.region(nativeBitmap,full,4)==null,"OOM key not retried each draw");
		BitmapReconstruction.clear();
		Rect fallbackRect = new Rect(0,0,8,8);
		Image fallbackSource = Image.createRGBImage(pixels,8,8,true);
		Bitmap.maxAllocationPixels = 300;
		Bitmap fallback = fallbackSource.bitmapForDrawing(fallbackRect,4);
		check(fallback.getWidth()==8 && fallbackRect.width()==8,"bitmap draw bypasses reconstruction allocation");
		int attempts = Bitmap.allocationAttempts;
		fallbackRect.set(0,0,8,8);
		check(fallbackSource.bitmapForDrawing(fallbackRect,4)==fallback,"fallback cache hit");
		check(Bitmap.allocationAttempts==attempts,"all failed factors retained; no alternating OOM retry");
		Bitmap.maxAllocationPixels = Integer.MAX_VALUE;
		BitmapReconstruction.clear();
		TextureResources.setRenderScale(4);
		Image lcdBackground=Image.createRGBImage(diagonal(352,416),352,416,true);
		Image lcdTarget=Image.createImage(352,416,0);
		lcdTarget.getGraphics().drawImage(lcdBackground,0,0,0);
		check(BitmapReconstruction.cachedPixels()==0,"4x background never activates implicit edge reconstruction");
		check(lcdTarget.getPixelsPerUnit()==4 && lcdTarget.getRenderBitmap().getWidth()==1408,"budget fallback retains 4x font/vector target");
		BitmapReconstruction.clear();
		Bitmap huge = Bitmap.createBitmap(1024,1024,Bitmap.Config.ARGB_8888);
		check(BitmapReconstruction.region(huge,new Rect(0,0,1024,1024),4)==null,"oversize fallback");

		// Native 1x path, existing high-res mutable backing and raw/3D pixels are not reconstructed.
		TextureResources.setRenderScale(1);
		Image originalImage = Image.createRGBImage(pixels,8,8,true);
		Image nativeTarget = Image.createImage(8,8,0);
		nativeTarget.getGraphics().drawImage(originalImage,0,0,0);
		equalsPixels(nativeTarget.getRenderBitmap(),pixels,"1x exact output");
		check(BitmapReconstruction.cachedEntries()==0,"1x cache bypass");
		TextureResources.setRenderScale(4);
		Image raw = Image.createImage(8,8,0); Bitmap rawBitmap = raw.getBitmap();
		rawBitmap.setPixel(0,0,GOLD);
		Image rawTarget = Image.createImage(8,8,0); rawTarget.getGraphics().drawImage(raw,0,0,0);
		check(raw.getPixelsPerUnit()==1 && raw.getRenderBitmap()==rawBitmap,"legacy backing stable");
		check(BitmapReconstruction.cachedEntries()==0,"raw 3D cache bypass");
		Image mutable = Image.createImage(8,8,0);
		Graphics mutableGraphics = mutable.getGraphics();
		mutableGraphics.setColor(GOLD); mutableGraphics.fillRect(0,0,1,1);
		Image mutableTarget = Image.createImage(8,8,0);
		mutableTarget.getGraphics().drawImage(mutable,0,0,0);
		check(BitmapReconstruction.cachedEntries()==0,"live backing bypass");
		mutableGraphics.setColor(BLUE); mutableGraphics.fillRect(0,0,1,1);
		mutableTarget.getGraphics().drawImage(mutable,0,0,0);
		check(mutableTarget.getRenderBitmap().pixel(0,0)==BLUE,"dynamic content never stale");
		comparison();
		System.out.println("BitmapReconstructionTest: " + checks + " checks passed (host raster fake; no Android GPU)");
	}
}
