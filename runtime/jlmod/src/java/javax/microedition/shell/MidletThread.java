/*
 *  Copyright 2020-2026 Yury Kharchenko
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package javax.microedition.shell;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.util.Log;

import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Displayable;
import javax.microedition.midlet.MIDlet;
import javax.microedition.media.RuntimeAudio;
import javax.microedition.midlet.MIDletStateChangeException;
import javax.microedition.util.ContextHolder;

import androidx.annotation.NonNull;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

public class MidletThread extends HandlerThread implements Handler.Callback {
	private static final String TAG = MidletThread.class.getName();
	private static final UncaughtExceptionHandler uncaughtExceptionHandler = (t, e) ->
			Log.e(TAG, "Error in thread: \"" + t + "\" after destroy app called", e);

	private static final int INIT = 0;
	private static final int START = 1;
	private static final int PAUSE = 2;
	private static final int DESTROY = 3;
	private static final int UNINITIALIZED = 0;
	private static final int INITIALIZED = 1;
	private static final int STARTED = 2;
	private static final int PAUSED = 3;
	private static final int DESTROYED = 4;
	private static volatile MidletThread instance;
	private final MicroLoader microLoader;
	private final String mainClass;
	private final long audioSession;
	private final LifecycleEventObserver activityLifecycleObserver = this::onActivityStateChanged;
	private MIDlet midlet;
	private Handler handler;
	private volatile int state;

	MidletThread(MicroLoader microLoader, String mainClass) {
		super("MidletMain");
		this.microLoader = microLoader;
		this.mainClass = mainClass;
		audioSession = RuntimeAudio.begin();
		instance = this;
		MicroActivity host = ContextHolder.getActivity();
		if (host != null && host.isInlineHostMode()) setUncaughtExceptionHandler((thread, error) -> {
			Log.e(TAG, "Inline MIDlet failed", error);
			// run() has restored its thread binding before the JVM invokes this handler.
			// Keep a retiring game's crash from finishing a replacement session.
			if (instance != this) return;
			Long previous = RuntimeAudio.enter(audioSession);
			try { notifyDestroyed(); }
			finally { RuntimeAudio.restore(previous); }
			host.runOnUiThread(() -> host.onInlineRuntimeError(error.toString(), error));
		});
	}

	public static synchronized void notifyDestroyed() {
		MidletThread retiring = instance;
		if (retiring == null || retiring.audioSession != RuntimeAudio.currentSession()) return;
		RuntimeAudio.end(retiring.audioSession);
		instance = null;
		retiring.state = DESTROYED;
		MicroActivity activity = ContextHolder.getActivity();
		if (activity != null) activity.runOnUiThread(() -> {
			activity.getLifecycle().removeObserver(retiring.activityLifecycleObserver);
			if (activity.isInlineHostMode()) activity.onInlineRuntimeDestroyed();
			else activity.finish();
		});
		retiring.quitSafely();
	}

	public static void notifyPaused() {
		MidletThread current = instance;
		if (current != null && current.audioSession == RuntimeAudio.currentSession()) current.state = PAUSED;
	}

	public static void resumeRequest() {
		MicroActivity activity = ContextHolder.getActivity();
		if (instance != null && instance.audioSession == RuntimeAudio.currentSession() && activity != null && activity.isVisible())
			instance.handler.obtainMessage(START).sendToTarget();
	}

	static void destroyApp() {
		MidletThread retiring = instance;
		if (retiring != null) RuntimeAudio.end(retiring.audioSession);
		MicroActivity activity = ContextHolder.getActivity();
		if (activity != null && !activity.isInlineHostMode()) Thread.setDefaultUncaughtExceptionHandler(uncaughtExceptionHandler);
		if (activity != null) {
			Displayable current = activity.getCurrent();
			if (current instanceof Canvas canvas) {
				canvas.postKeyPressed(Canvas.KEY_END);
				canvas.postKeyReleased(Canvas.KEY_END);
			}
		}
		if (retiring != null) {
			retiring.handler.obtainMessage(DESTROY).sendToTarget();
		}
	}

	@Override
	public void run() {
		Long previous = RuntimeAudio.enter(audioSession);
		try { super.run(); }
		finally { RuntimeAudio.restore(previous); }
	}

	@Override
	public void start() {
		super.start();
		handler = new Handler(getLooper(), this);
		ContextHolder.getActivity().getLifecycle().addObserver(activityLifecycleObserver);
	}

	@Override
	public boolean handleMessage(@NonNull Message msg) {
		switch (msg.what) {
			case INIT:
				if (state != UNINITIALIZED) {
					break;
				}
				try {
					midlet = microLoader.loadMIDlet(this.mainClass);
					state = INITIALIZED;
				} catch (Throwable t) {
					throw new RuntimeException("Init midlet failed", t);
				}
				break;
			case START:
				if (state != INITIALIZED) {
					if (state != PAUSED) {
						break;
					} else if (microLoader.params.skipResumeCall) {
						state = STARTED;
						break;
					}
				}
				try {
					state = STARTED;
					midlet.startApp();
				} catch (MIDletStateChangeException e) {
					state = PAUSED;
					Log.w(TAG, "Midlet doesn't want to start!", e);
				} catch (Throwable t) {
					state = DESTROYED;
					throw new RuntimeException("Failed startApp", t);
				}
				break;
			case PAUSE:
				if (state != STARTED) {
					break;
				}
				try {
					midlet.pauseApp();
					state = PAUSED;
				} catch (Throwable t) {
					state = DESTROYED;
					try {
						midlet.destroyApp(true);
					} catch (MIDletStateChangeException ignored) {}
					throw new RuntimeException("Filed pauseApp", t);
				}
				break;
			case DESTROY:
				if (state == DESTROYED) {
					notifyDestroyed();
					break;
				}
				state = DESTROYED;
				try {
					midlet.destroyApp(true);
				} catch (MIDletStateChangeException e) {
					Log.w(TAG, "Midlet didn't want to die!", e);
				} catch (Throwable t) {
					Log.e(TAG, "Filed destroyApp:", t);
				}
				notifyDestroyed();
				break;
		}
		return true;
	}

	private void onActivityStateChanged(LifecycleOwner lifecycleOwner, Lifecycle.Event event) {
		switch (event) {
			case ON_CREATE -> handler.obtainMessage(INIT).sendToTarget();
			case ON_START -> handler.obtainMessage(START).sendToTarget();
			case ON_STOP -> handler.obtainMessage(PAUSE).sendToTarget();
			case ON_DESTROY -> handler.obtainMessage(DESTROY).sendToTarget();
		}
	}
}
