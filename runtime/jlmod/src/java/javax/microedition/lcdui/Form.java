/*
 * Copyright 2012 Kulikov Dmitriy
 * Copyright 2015-2016 Nickolay Savchenko
 * Copyright 2017-2018 Nikita Shakarun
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

import android.content.Context;
import android.util.TypedValue;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.IdentityHashMap;

import javax.microedition.lcdui.event.SimpleEvent;
import javax.microedition.util.ContextHolder;

public class Form extends Screen {
	private static final float BORDER_PADDING = 7;

	private final ArrayList<Item> items = new ArrayList<>();
	private ItemStateListener listener;

	private ScrollView scrollview;
	private LinearLayout layout;

	public Form(String title) {
		setTitle(title);
	}

	public Form(String title, Item[] elements) {
		setTitle(title);
		// null array is correct: create empty Form
		if (elements == null) {
			return;
		}
		IdentityHashMap<Item, Boolean> seen = new IdentityHashMap<>();
		for (int i = 0, elementsLength = elements.length; i < elementsLength; i++) {
			Item item = elements[i];
			if (item == null) {
				throw new NullPointerException("Item at index " + i + " is null");
			}
			if (item.hasOwner() || seen.put(item, Boolean.TRUE) != null) {
				throw new IllegalStateException("Item at index " + i + " is already owned by a container");
			}
		}
		for (Item item : elements) {
			items.add(item);
			item.setOwner(this);
		}
	}

	public Item get(int index) {
		synchronized (items) {
			return items.get(index);
		}
	}

	public int size() {
		synchronized (items) {
			return items.size();
		}
	}

	private Item[] snapshotItems() {
		synchronized (items) {
			return items.toArray(new Item[0]);
		}
	}

	/** UI callbacks reconcile the current model, never replay stale indexed edits. */
	private void syncItemViews() {
		LinearLayout target = layout;
		if (target == null) return;
		ArrayList<View> views = new ArrayList<>();
		for (Item item : snapshotItems()) {
			if (item.getOwner() == this) views.add(item.getItemView());
		}
		for (int i = target.getChildCount() - 1; i >= 0; i--) {
			if (!views.contains(target.getChildAt(i))) target.removeViewAt(i);
		}
		for (int i = 0; i < views.size(); i++) {
			View view = views.get(i);
			if (i < target.getChildCount() && target.getChildAt(i) == view) continue;
			if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
			target.addView(view, i);
		}
	}

	public int append(String text) {
		return append(new StringItem(null, text));
	}

	public int append(Image img) {
		return append(new ImageItem(null, img, ImageItem.LAYOUT_DEFAULT, null));
	}

	public int append(Item item) {
		int index;
		synchronized (items) {
			if (item.hasOwner()) throw new IllegalStateException();
			index = items.size();
			items.add(item);
			item.setOwner(this);
		}
		ViewHandler.postEvent(this::syncItemViews);
		return index;
	}

	public void insert(int index, Item item) {
		synchronized (items) {
			if (item.hasOwner()) throw new IllegalStateException();
			items.add(index, item);
			item.setOwner(this);
		}
		ViewHandler.postEvent(this::syncItemViews);
	}

	public void set(int index, Item item) {
		synchronized (items) {
			if (item.hasOwner()) throw new IllegalStateException();
			items.set(index, item).setOwner(null);
			item.setOwner(this);
		}
		ViewHandler.postEvent(this::syncItemViews);
	}

	public void delete(int index) {
		synchronized (items) {
			items.remove(index).setOwner(null);
		}
		ViewHandler.postEvent(this::syncItemViews);
	}

	public void deleteAll() {
		synchronized (items) {
			for (Item item : items) item.setOwner(null);
			items.clear();
		}
		ViewHandler.postEvent(this::syncItemViews);
	}

	public void setItemStateListener(ItemStateListener listener) {
		this.listener = listener;
	}

	void notifyItemStateChanged(Item item) {
		Display.postEvent(new SimpleEvent() {
			@Override
			public void process() {
				ItemStateListener l = listener;
				if (l != null) {
					l.itemStateChanged(item);
				}
			}
		});
	}

	@Override
	View getScreenView() {
		if (scrollview == null) {
			Context context = ContextHolder.getActivity();

			layout = new LinearLayout(context);
			layout.setOrientation(LinearLayout.VERTICAL);

			int padding = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, BORDER_PADDING, context.getResources().getDisplayMetrics()));
			layout.setPadding(padding, padding, padding, padding);

			scrollview = new ScrollView(context);
			scrollview.addView(layout);

			// A queued append may already be represented by this initial snapshot.
			// Its later callback must be harmless rather than add a second editor.
			syncItemViews();
		}

		return scrollview;
	}

	@Override
	void clearScreenView() {
		scrollview = null;
		layout = null;

		for (Item item : snapshotItems()) {
			if (item.getOwner() == this) item.clearItemView();
		}
	}

	public void contextMenuItemSelected(MenuItem menuitem) {
		for (Item item : snapshotItems()) {
			if (menuitem.getGroupId() == item.hashCode() && item.contextMenuItemSelected(menuitem)) {
				return;
			}
		}
	}
}
