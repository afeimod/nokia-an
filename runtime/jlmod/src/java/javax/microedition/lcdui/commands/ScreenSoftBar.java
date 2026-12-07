/*
 * Copyright 2019-2023 Yury Kharchenko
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

package javax.microedition.lcdui.commands;

import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.PopupWindow;

import java.util.Collections;
import java.util.List;

import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Screen;
import javax.microedition.lcdui.TextBox;
import javax.microedition.shell.MicroActivity;
import javax.microedition.util.ContextHolder;

import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.databinding.JlmodSoftButtonBarBinding;

public class ScreenSoftBar extends AbstractSoftKeysBar {
	private final JlmodSoftButtonBarBinding binding;

	public ScreenSoftBar(Screen target, ViewGroup root, List<Command> commands) {
		super(target);
		MicroActivity host = ContextHolder.getActivity();
		if (host.isInlineHostMode() && (target instanceof TextBox || target instanceof Form)) {
			Button done = new Button(root.getContext());
			done.setText("完成输入");
			done.setAllCaps(false);
			done.setOnClickListener(view -> {
				if (host.getCurrent() == target) host.finishInlineTextInput();
			});
			root.addView(done, new LinearLayout.LayoutParams(-1, -2));
			host.prepareInlineScreenView(done);
		}
		binding = JlmodSoftButtonBarBinding.inflate(LayoutInflater.from(root.getContext()), root, true);
		binding.softLeft.setOnClickListener(this::onClick);
		binding.softMiddle.setOnClickListener(this::onClick);
		binding.softRight.setOnClickListener(this::onClick);
		Collections.sort(commands);
		onCommandsChanged(commands);
	}

	private void onClick(View button) {
		Object tag = button.getTag();
		if (tag == null) {
			showMenu();
		} else {
			fireCommand((Command) tag);
		}
	}

	public boolean dispatchHostSoftKey(int keyCode) {
		if (commands.isEmpty()) return false;
		if (keyCode == KeyEvent.KEYCODE_SOFT_LEFT) return binding.softLeft.performClick();
		if (keyCode == KeyEvent.KEYCODE_SOFT_RIGHT && binding.softRight.getVisibility() == View.VISIBLE)
			return binding.softRight.performClick();
		return false;
	}

	@Override
	protected void onCommandsChanged(List<Command> list) {
		List<Command> commands = this.commands;
		commands.clear();
		commands.addAll(list);
		int size = commands.size();
		if (size == 0) {
			binding.softLeft.setTag(null);
			binding.softMiddle.setTag(null);
			binding.softRight.setTag(null);
			binding.softLeft.setText("");
			binding.softMiddle.setText("");
			binding.softRight.setText("");
			binding.softBar.setVisibility(View.GONE);
			return;
		}
		switch (size) {
			case 1:
				Command c = commands.get(0);
				binding.softLeft.setText(c.getAndroidLabel());
				binding.softLeft.setTag(c);

				binding.softMiddle.setVisibility(View.INVISIBLE);
				binding.softMiddle.setText("");
				binding.softMiddle.setTag(null);

				binding.softRight.setVisibility(View.INVISIBLE);
				binding.softRight.setText("");
				binding.softRight.setTag(null);
				break;
			case 2:
				c = commands.get(0);
				binding.softLeft.setText(c.getAndroidLabel());
				binding.softLeft.setTag(c);

				binding.softMiddle.setVisibility(View.INVISIBLE);
				binding.softMiddle.setText("");
				binding.softMiddle.setTag(null);

				binding.softRight.setVisibility(View.VISIBLE);
				c = commands.get(1);
				binding.softRight.setText(c.getAndroidLabel());
				binding.softRight.setTag(c);
				break;
			case 3:
				c = commands.get(0);
				binding.softLeft.setText(c.getAndroidLabel());
				binding.softLeft.setTag(c);

				binding.softMiddle.setVisibility(View.VISIBLE);
				c = commands.get(1);
				binding.softMiddle.setText(c.getAndroidLabel());
				binding.softMiddle.setTag(c);

				binding.softRight.setVisibility(View.VISIBLE);
				c = commands.get(2);
				binding.softRight.setText(c.getAndroidLabel());
				binding.softRight.setTag(c);
				break;
			default:
				c = commands.get(0);
				binding.softLeft.setText(c.getAndroidLabel());
				binding.softLeft.setTag(c);

				binding.softMiddle.setVisibility(View.VISIBLE);
				c = commands.get(1);
				binding.softMiddle.setText(c.getAndroidLabel());
				binding.softMiddle.setTag(c);

				binding.softRight.setVisibility(View.VISIBLE);
				binding.softRight.setText(R.string.jlmod_cmd_menu);
				binding.softRight.setTag(null);
		}
		binding.softBar.setVisibility(ContextHolder.getActivity().isInlineGuestChromeVisible()
				? View.VISIBLE : View.GONE);
	}

	public void showMenu() {
		PopupWindow popup = prepareMenu(2);
		int y = binding.softRight.getHeight();
		View rootView = binding.softRight.getRootView();
		popup.setWidth(Math.min(rootView.getWidth(), rootView.getHeight()) / 2);
		popup.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
		popup.showAtLocation(rootView, Gravity.RIGHT | Gravity.BOTTOM, 0, y);
	}
}
