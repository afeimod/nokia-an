/*
 * Copyright 2018 Nikita Shakarun
 * Copyright 2020-2026 Yury Kharchenko
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package javax.microedition.lcdui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import javax.microedition.lcdui.event.RunnableEvent;
import javax.microedition.util.ContextHolder;

public abstract class CustomItem extends Item {
	private static final String TAG = "lcdui.CustomItem";
	protected static final int KEY_PRESS = 4;
	protected static final int KEY_RELEASE = 8;
	protected static final int KEY_REPEAT = 16;
	protected static final int NONE = 0;
	protected static final int POINTER_DRAG = 128;
	protected static final int POINTER_PRESS = 32;
	protected static final int POINTER_RELEASE = 64;
	protected static final int TRAVERSE_HORIZONTAL = 1;
	protected static final int TRAVERSE_VERTICAL = 2;

	private volatile InnerView view;
	// Guest drawing is event-queue owned. Android only receives completed snapshots.
	private Image offscreen;
	private volatile Image presented;
	private volatile int contentWidth = 1, contentHeight = 1;
	private final RectF bounds = new RectF();

	private class InnerView extends View {
		public InnerView(Context context) {
			super(context);
			setWillNotDraw(false);
		}

		@Override
		protected void onSizeChanged(int w, int h, int oldw, int oldh) {
			super.onSizeChanged(w, h, oldw, oldh);
			updateSize();
			repaint();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			Image frame = presented;
			if (frame != null) frame.drawTo(canvas, bounds, null);
		}

		@SuppressLint("ClickableViewAccessibility")
		@Override
		public boolean onTouchEvent(MotionEvent event) {
			int action = event.getActionMasked();
			if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE
					&& action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL)
				return super.onTouchEvent(event);
			int x = convertPointerX(event.getX()), y = convertPointerY(event.getY());
			InnerView target = this;
			// A BT/payment command can wait or take a game lock. The Android input
			// dispatcher must return before invoking any overridable MIDlet method.
			Display.postEvent(RunnableEvent.getInstance(() -> {
				if (view != target) return;
				switch (action) {
					case MotionEvent.ACTION_DOWN: pointerPressed(x, y); break;
					case MotionEvent.ACTION_MOVE: pointerDragged(x, y); break;
					default: pointerReleased(x, y); break;
				}
			}));
			super.onTouchEvent(event);
			return true;
		}
	}

	protected CustomItem(String label) {
		setLabel(label);
	}

	public int getGameAction(int keyCode) {
		return 0;
	}

	protected final int getInteractionModes() {
		return 0;
	}

	protected abstract int getMinContentWidth();

	protected abstract int getMinContentHeight();

	protected abstract int getPrefContentWidth(int height);

	protected abstract int getPrefContentHeight(int width);

	protected abstract void paint(Graphics g, int w, int h);

	protected void sizeChanged(int w, int h) {
	}

	protected final void invalidate() {
	}

	protected final void repaint() {
		repaint(0, 0, contentWidth, contentHeight);
	}

	protected final void repaint(int x, int y, int width, int height) {
		InnerView target = view;
		if (target == null) return;
		Display.postEvent(RunnableEvent.getInstance(() -> {
			if (view != target || offscreen == null) return;
			Graphics graphics = offscreen.getSingleGraphics();
			graphics.reset(x, y, x + width, y + height);
			try {
				paint(graphics, contentWidth, contentHeight);
			} catch (Throwable t) {
				Log.e(TAG, "repaint: ", t);
			}
			if (view != target) return;
			Image frame = Image.createImage(offscreen);
			ViewHandler.postEvent(() -> {
				if (view != target) return;
				presented = frame;
				target.postInvalidate();
			});
		}));
	}

	protected boolean traverse(int dir, int viewportWidth, int viewportHeight, int[] visRect_inout) {
		return false;
	}

	protected void traverseOut() {
	}

	protected void showNotify() {
	}

	protected void hideNotify() {
	}

	protected void keyPressed(int keyCode) {
	}

	protected void keyRepeated(int keyCode) {
	}

	protected void keyReleased(int keyCode) {
	}

	protected void pointerPressed(int x, int y) {
	}

	protected void pointerDragged(int x, int y) {
	}

	protected void pointerReleased(int x, int y) {
	}

	private int convertPointerX(float x) {
		return bounds.right > 0 ? (int) (x * contentWidth / bounds.right) : 0;
	}

	private int convertPointerY(float y) {
		return bounds.bottom > 0 ? (int) (y * contentHeight / bounds.bottom) : 0;
	}

	private void updateSize() {
		InnerView target = view;
		if (target == null) return;
		float scale = target.getWidth() / (float) contentWidth;
		bounds.right = contentWidth * scale;
		bounds.bottom = contentHeight * scale;
		target.setMinimumHeight((int) bounds.bottom);
	}

	@Override
	View getItemContentView() {
		if (view == null) {
			InnerView target = new InnerView(ContextHolder.getActivity());
			view = target;
			target.setOnClickListener(v -> fireDefaultCommandAction());
			Display.postEvent(RunnableEvent.getInstance(() -> {
				if (view != target) return;
				int width = Math.max(1, getMinContentWidth());
				int height = Math.max(1, getMinContentHeight());
				if (view != target) return;
				contentWidth = width;
				contentHeight = height;
				offscreen = Image.createImage(width, height, 0);
				ViewHandler.postEvent(() -> {
					if (view != target) return;
					target.setMinimumWidth(width);
					target.setMinimumHeight(height);
					updateSize();
					repaint();
				});
			}));
		}
		return view;
	}

	@Override
	void clearItemContentView() {
		view = null;
		presented = null;
	}
}
