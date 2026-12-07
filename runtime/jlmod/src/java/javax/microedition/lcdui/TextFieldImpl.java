/*
 * Copyright 2012 Kulikov Dmitriy
 * Copyright 2019 Nikita Shakarun
 * Copyright 2021-2026 Yury Kharchenko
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

import static android.text.InputType.TYPE_CLASS_NUMBER;
import static android.text.InputType.TYPE_CLASS_PHONE;
import static android.text.InputType.TYPE_CLASS_TEXT;
import static android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL;
import static android.text.InputType.TYPE_NUMBER_FLAG_SIGNED;
import static android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
import static android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS;
import static android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
import static android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
import static android.text.InputType.TYPE_TEXT_VARIATION_URI;

import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.widget.EditText;

import androidx.appcompat.widget.AppCompatEditText;

import javax.microedition.lcdui.event.SimpleEvent;

class TextFieldImpl {
	private volatile EditText textview;
	private volatile String text = "";
	private volatile int maxSize;
	private volatile int constraints;
	private volatile int caret;
	// UI-thread owned; programmatic changes must not be reported as user ItemState changes.
	private boolean applying;
	private int appliedMaxSize = -1, appliedConstraints = -1;

	private final SimpleEvent msgApply = new SimpleEvent() {
		@Override public void process() { applyToView(); }
	};

	private void postApply() {
		if (textview != null) ViewHandler.postEvent(msgApply);
	}

	synchronized void setString(String value) {
		value = value == null ? "" : value;
		if (value.length() > maxSize) throw new IllegalArgumentException("text length exceeds max size");
		text = value;
		caret = Math.min(caret, value.length());
		postApply();
	}

	synchronized void insert(String src, int pos) {
		if (src == null) throw new NullPointerException("src");
		// MIDP clamps insertion offsets to the existing text bounds.
		int position = Math.max(0, Math.min(pos, text.length()));
		setString(new StringBuilder(text).insert(position, src).toString());
	}

	String getString() { return text; }
	int size() { return text.length(); }

	synchronized int setMaxSize(int value) {
		if (value <= 0) throw new IllegalArgumentException("max size must be > 0");
		maxSize = value;
		if (text.length() > value) text = text.substring(0, value);
		caret = Math.min(caret, text.length());
		postApply();
		return value;
	}

	int getMaxSize() { return maxSize; }

	void setConstraints(int value) {
		int kind = value & TextField.CONSTRAINT_MASK;
		if (kind < TextField.ANY || kind > TextField.DECIMAL)
			throw new IllegalArgumentException("invalid text constraints");
		constraints = value;
		postApply();
	}

	int getConstraints() { return constraints; }

	int getChars(char[] data) {
		String value = text;
		value.getChars(0, value.length(), data, 0);
		return value.length();
	}

	int getCaretPosition() { return caret; }

	synchronized void delete(int offset, int length) {
		if (offset < 0 || length < 0 || offset > text.length() - length)
			throw new StringIndexOutOfBoundsException();
		setString(new StringBuilder(text).delete(offset, offset + length).toString());
	}

	private void applyToView() {
		EditText editor = textview;
		if (editor == null) return;
		String value;
		int limit, flags;
		synchronized (this) { value = text; limit = maxSize; flags = constraints; }
		int selection = Math.max(0, Math.min(caret, value.length()));
		applying = true;
		try {
			if (appliedMaxSize != limit) {
				editor.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
				appliedMaxSize = limit;
			}
			if (appliedConstraints != flags) {
				int inputType = switch (flags & TextField.CONSTRAINT_MASK) {
					case TextField.EMAILADDR -> TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
					case TextField.NUMERIC -> TYPE_CLASS_NUMBER | TYPE_NUMBER_FLAG_SIGNED;
					case TextField.PHONENUMBER -> TYPE_CLASS_PHONE;
					case TextField.URL -> TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI;
					case TextField.DECIMAL -> TYPE_CLASS_NUMBER | TYPE_NUMBER_FLAG_SIGNED | TYPE_NUMBER_FLAG_DECIMAL;
					default -> TYPE_CLASS_TEXT;
				};
				if ((flags & (TextField.NON_PREDICTIVE | TextField.SENSITIVE | TextField.PASSWORD)) != 0)
					inputType |= TYPE_TEXT_FLAG_NO_SUGGESTIONS;
				if ((flags & TextField.PASSWORD) != 0) inputType |=
						(flags & TextField.CONSTRAINT_MASK) == TextField.NUMERIC
								? android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
								: android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD;
				if ((flags & TextField.INITIAL_CAPS_WORD) != 0) inputType |= TYPE_TEXT_FLAG_CAP_WORDS;
				if ((flags & TextField.INITIAL_CAPS_SENTENCE) != 0) inputType |= TYPE_TEXT_FLAG_CAP_SENTENCES;
				editor.setInputType(inputType);
				editor.setSingleLine(true);
				editor.setMaxLines(50);
				editor.setHorizontallyScrolling(false);
				editor.setEnabled((flags & TextField.UNEDITABLE) == 0);
				editor.setTransformationMethod((flags & TextField.PASSWORD) != 0
						? PasswordTransformationMethod.getInstance() : null);
				appliedConstraints = flags;
			}
			if (!value.contentEquals(editor.getText())) editor.setText(value);
			if (editor.getSelectionEnd() != Math.min(selection, editor.length()))
				editor.setSelection(Math.min(selection, editor.length()));
		} finally { applying = false; }
	}

	EditText getView(Context context, Item item) {
		if (textview == null) {
			EditText editor = new AppCompatEditText(context) {
				@Override protected void onSelectionChanged(int start, int end) {
					super.onSelectionChanged(start, end);
					if (textview == this && !applying) caret = Math.max(0, end);
				}
			};
			textview = editor;
			appliedMaxSize = appliedConstraints = -1;
			applyToView();
			editor.addTextChangedListener(new TextWatcher() {
				@Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
				@Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
				@Override public void afterTextChanged(Editable s) {
					if (textview != editor || applying) return;
					synchronized (TextFieldImpl.this) {
						text = s.toString();
						caret = Math.max(0, Math.min(editor.getSelectionEnd(), text.length()));
					}
					if (item != null) item.postStateChanged();
				}
			});
			javax.microedition.shell.MicroActivity host = javax.microedition.util.ContextHolder.getActivity();
			if (host != null) host.prepareInlineTextInput(editor);
		}
		return textview;
	}

	void clearScreenView() { textview = null; }
}
