/* Copyright 2026. Licensed under the Apache License, Version 2.0. */
package javax.microedition.lcdui.graphics;

import java.util.Arrays;

/** Immutable Android 4x5 color matrix; offsets use 0..255, GLES uniforms use 0..1. */
public final class LcdColorMatrix {
	public static final LcdColorMatrix IDENTITY = new LcdColorMatrix(new float[]{
		1,0,0,0,0, 0,1,0,0,0, 0,0,1,0,0, 0,0,0,1,0});
	private final float[] androidMatrix;
	final float[] rows = new float[16];
	final float[] bias = new float[4];

	private LcdColorMatrix(float[] source) {
		androidMatrix = source.clone();
		for (int row = 0; row < 4; row++) {
			System.arraycopy(source, row * 5, rows, row * 4, 4);
			bias[row] = source[row * 5 + 4] / 255f;
		}
	}

	/** A null matrix resets the host override. The caller may freely reuse its array. */
	public static LcdColorMatrix fromAndroid(float[] source) {
		if (source == null) return IDENTITY;
		if (source.length != 20) throw new IllegalArgumentException("LCD matrix must have 20 values");
		for (float value : source) if (Float.isNaN(value) || Float.isInfinite(value))
			throw new IllegalArgumentException("LCD matrix values must be finite");
		return Arrays.equals(source, IDENTITY.androidMatrix) ? IDENTITY : new LcdColorMatrix(source);
	}

	public float[] toAndroid() { return androidMatrix.clone(); }
	public boolean isIdentity() { return this == IDENTITY; }
	public boolean sameAs(LcdColorMatrix other) { return Arrays.equals(androidMatrix, other.androidMatrix); }

	/** Used for the opaque Surface clear surrounding the fitted game quad. */
	public int transformArgb(int color) {
		int red = (color >>> 16) & 255, green = (color >>> 8) & 255;
		int blue = color & 255, alpha = color >>> 24;
		int result = 0;
		for (int row = 0; row < 4; row++) {
			int offset = row * 5;
			float value = androidMatrix[offset] * red + androidMatrix[offset + 1] * green
					+ androidMatrix[offset + 2] * blue + androidMatrix[offset + 3] * alpha
					+ androidMatrix[offset + 4];
			int channel = Math.max(0, Math.min(255, Math.round(value)));
			result |= channel << (row == 3 ? 24 : (2 - row) * 8);
		}
		return result;
	}

	/** Wrap the final result of either generated or legacy GLES2 fragment shaders. */
	public static String wrapFragment(String fragment) {
		String renamed = fragment.replaceAll("\\bvoid\\s+main\\s*\\(\\s*(?:void\\s*)?\\)", "void lcd_source_main()");
		if (renamed.equals(fragment)) throw new IllegalArgumentException("LCD fragment has no main");
		return renamed + "\nuniform mediump vec4 u_lcdRow0;\nuniform mediump vec4 u_lcdRow1;\n"
				+ "uniform mediump vec4 u_lcdRow2;\nuniform mediump vec4 u_lcdRow3;\nuniform mediump vec4 u_lcdBias;\n"
				+ "void main(){lcd_source_main();mediump vec4 c=gl_FragColor;"
				+ "gl_FragColor=clamp(vec4(dot(u_lcdRow0,c),dot(u_lcdRow1,c),"
				+ "dot(u_lcdRow2,c),dot(u_lcdRow3,c))+u_lcdBias,0.0,1.0);}\n";
	}
}
