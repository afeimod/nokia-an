/* Copyright 2026. Licensed under the Apache License, Version 2.0. */
package javax.microedition.lcdui.graphics;

import static android.opengl.GLES20.*;

/** Per-program locations and immutable last-upload snapshot. GL-thread confined. */
final class LcdColorUniforms {
	private final int[] locations = new int[5];
	private LcdColorMatrix uploaded;

	LcdColorUniforms(int program) {
		for (int row = 0; row < 4; row++) locations[row] = glGetUniformLocation(program, "u_lcdRow" + row);
		locations[4] = glGetUniformLocation(program, "u_lcdBias");
	}

	void bind(LcdColorMatrix matrix) {
		if (uploaded == matrix) return;
		for (int row = 0; row < 4; row++) glUniform4fv(locations[row], 1, matrix.rows, row * 4);
		glUniform4fv(locations[4], 1, matrix.bias, 0);
		uploaded = matrix;
	}
}
