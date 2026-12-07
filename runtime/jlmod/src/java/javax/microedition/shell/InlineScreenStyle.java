package javax.microedition.shell;

import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import javax.microedition.lcdui.list.CompoundAdapter;

/** Native MIDP Screens use LCD pixels, not the phone's Android sp/dp density. */
public final class InlineScreenStyle {
	private final int background, foreground, accent, cursorColor;
	private final float scale;

	public InlineScreenStyle(int background, int foreground, int accent, int viewportWidth) {
		this.background = background | 0xff000000;
		this.foreground = foreground | 0xff000000;
		this.accent = accent | 0xff000000;
		double bgLuminance = luminance(this.background), accentLuminance = luminance(this.accent);
		double contrast = (Math.max(bgLuminance, accentLuminance) + 0.05)
				/ (Math.min(bgLuminance, accentLuminance) + 0.05);
		cursorColor = contrast >= 3 ? this.accent : this.foreground;
		scale = viewportWidth > 0 ? viewportWidth / 240f : 1f;
	}

	private static double luminance(int color) {
		return 0.2126 * linear((color >> 16) & 255)
				+ 0.7152 * linear((color >> 8) & 255) + 0.0722 * linear(color & 255);
	}

	private static double linear(int channel) {
		double value = channel / 255.0;
		return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
	}

	private int pixels(float logical) { return Math.max(1, Math.round(logical * scale)); }

	public void applyScreen(View root) {
		root.setBackgroundColor(background);
		if (root instanceof TextView && !(root instanceof EditText)) {
			// Adapter XML rows otherwise retain density-based padding/minimum height.
			((TextView) root).setMinHeight(0);
			root.setMinimumHeight(pixels(24));
			root.setPadding(pixels(4), pixels(4), pixels(4), pixels(4));
		}
		applyContent(root);
	}

	public void applyContent(View view) {
		if (view instanceof TextView) {
			TextView text = (TextView) view;
			text.setTextColor(foreground);
			text.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * scale);
			text.setIncludeFontPadding(false);
			if (view instanceof Button) {
				text.setMinHeight(0);
				text.setMinWidth(0);
				view.setMinimumWidth(0);
				view.setMinimumHeight(pixels(26));
				view.setPadding(pixels(4), pixels(4), pixels(4), pixels(4));
			}
			if (view instanceof EditText) {
				EditText editor = (EditText) view;
				editor.setHintTextColor((foreground & 0x00ffffff) | 0x99000000);
				editor.setHighlightColor((accent & 0x00ffffff) | 0x66000000);
				editor.setGravity(Gravity.TOP | Gravity.START);
				editor.setMinWidth(0);
				editor.setMinimumWidth(0);
				editor.setMinHeight(0);
				editor.setMinimumHeight(pixels(24));
				editor.setPadding(pixels(4), pixels(4), pixels(4), pixels(4));
				GradientDrawable field = new GradientDrawable();
				field.setColor(background);
				field.setStroke(pixels(1), accent);
				editor.setBackground(field);
				if (Build.VERSION.SDK_INT >= 29) {
					GradientDrawable cursor = new GradientDrawable();
					cursor.setColor(cursorColor);
					cursor.setSize(pixels(1), pixels(15));
					editor.setTextCursorDrawable(cursor);
				}
			}
		}
		if (view instanceof ViewGroup) {
			ViewGroup group = (ViewGroup) view;
			for (int i = 0; i < group.getChildCount(); i++) {
				View child = group.getChildAt(i);
				if (view instanceof ScrollView)
					child.setPadding(pixels(4), pixels(4), pixels(4), pixels(4));
				applyContent(child);
			}
		}
		if (view instanceof AdapterView) {
			Object adapter = ((AdapterView<?>) view).getAdapter();
			// Rebind rows on theme/width changes, retaining adapter-owned selection.
			if (adapter instanceof CompoundAdapter) ((CompoundAdapter) adapter).notifyDataSetChanged();
		}
	}
}
