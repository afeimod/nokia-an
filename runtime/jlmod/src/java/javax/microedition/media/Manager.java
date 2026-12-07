/*
 * Copyright 2012 Kulikov Dmitriy
 * Copyright 2017-2020 Nikita Shakarun
 * Copyright 2021-2023 Yury Kharchenko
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

package javax.microedition.media;

import android.Manifest;
import android.webkit.MimeTypeMap;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.microedition.io.Connector;
import javax.microedition.media.protocol.DataSource;
import javax.microedition.media.protocol.SourceStream;
import javax.microedition.media.tone.ToneManager;
import javax.microedition.util.ContextHolder;

import ru.woesss.j2me.mmapi.Plugin;
import ru.woesss.j2me.mmapi.synth.SynthPluginFactory;

public class Manager {
	public static final String TONE_DEVICE_LOCATOR = "device://tone";
	public static final String MIDI_DEVICE_LOCATOR = "device://midi";

	private static final String RESOURCE_LOCATOR = "resource://";
	private static final String FILE_LOCATOR = "file://";
	private static final String CAPTURE_AUDIO_LOCATOR = "capture://audio";
	private static final TimeBase DEFAULT_TIMEBASE = () -> System.nanoTime() / 1000L;
	private static final List<Plugin> PLUGINS = new ArrayList<>();

	public static Player createPlayer(String locator) throws IOException, MediaException {
		long ticket = RuntimeAudio.creationTicket();
		return RuntimeAudio.track(ticket, createPlayerImpl(locator));
	}

	private static Player createPlayerImpl(String locator) throws IOException, MediaException {
		if (locator == null) {
			throw new IllegalArgumentException();
		}
		if (MIDI_DEVICE_LOCATOR.equals(locator) || TONE_DEVICE_LOCATOR.equals(locator)) {
			for (Plugin plugin : PLUGINS) {
				Player player = plugin.createPlayer(locator);
				if (player != null) {
					return player;
				}
			}
			return new MicroPlayer(locator);
		} else if (locator.startsWith(FILE_LOCATOR) || locator.startsWith(RESOURCE_LOCATOR)) {
			String extension = locator.substring(locator.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
			String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
			try (InputStream stream = Connector.openInputStream(locator)) {
				return createPlayer(stream, type);
			}
		} else if (locator.startsWith(CAPTURE_AUDIO_LOCATOR) &&
				ContextHolder.requestPermission(Manifest.permission.RECORD_AUDIO)) {
			return new RecordPlayer();
		} else {
			return new BasePlayer();
		}
	}

	public static Player createPlayer(DataSource source) throws IOException, MediaException {
		long ticket = RuntimeAudio.creationTicket();
		return RuntimeAudio.track(ticket, createPlayerImpl(source));
	}

	private static Player createPlayerImpl(DataSource source) throws IOException, MediaException {
		if (source == null) {
			throw new IllegalArgumentException();
		}
		String type = normalizeContentType(source.getContentType());
		if (!isSupportedContentType(type)) {
			return new BasePlayer();
		}
		source.connect();
		try {
			SourceStream[] sourceStreams = source.getStreams();
			if (sourceStreams == null || sourceStreams.length == 0) {
				throw new MediaException("DataSource has no streams");
			}
			// A source may only know its type after connect(). Use the same plugin
			// and decoder selection as InputStream players after caching its bytes.
			return createPlayer(new InternalSourceStream(sourceStreams[0]), source.getContentType());
		} finally {
			source.disconnect();
		}
	}

	public static Player createPlayer(final InputStream stream, String type)
			throws IOException, MediaException {
		long ticket = RuntimeAudio.creationTicket();
		return RuntimeAudio.track(ticket, createPlayerImpl(stream, type));
	}

	private static Player createPlayerImpl(final InputStream stream, String type)
			throws IOException, MediaException {
		if (stream == null) {
			throw new IllegalArgumentException();
		}
		type = normalizeContentType(type);
		InternalDataSource datasource = new InternalDataSource(stream, type);
		for (Plugin plugin : PLUGINS) {
			Player player = plugin.createPlayer(datasource);
			if (player != null) {
				return player;
			}
		}
		if (isSupportedContentType(type)) {
			return new MicroPlayer(datasource);
		} else {
			datasource.disconnect();
			return new BasePlayer();
		}
	}

	private static boolean isSupportedContentType(String type) {
		// A null MIME type asks the decoder to identify the cached content.
		return type == null || Arrays.asList(getSupportedContentTypes(null)).contains(type);
	}

	private static String normalizeContentType(String type) {
		if (type == null) {
			return null;
		}
		int parameters = type.indexOf(';');
		if (parameters >= 0) {
			type = type.substring(0, parameters);
		}
		type = type.trim().toLowerCase(Locale.ROOT);
		return switch (type) {
			case "" -> null;
			case "audio/mid", "audio/x-mid", "audio/sp-midi", "audio/x-sp-midi", "audio/x-midi" -> "audio/midi";
			case "audio/wave", "audio/vnd.wave", "audio/x-wav" -> "audio/wav";
			case "audio/x-mp3", "audio/mpeg3", "audio/x-mpeg" -> "audio/mpeg";
			default -> type;
		};
	}

	public static String[] getSupportedContentTypes(String str) {
		return new String[]{"audio/wav", "audio/x-wav", "audio/midi", "audio/x-midi",
				"audio/mpeg", "audio/aac", "audio/amr", "audio/amr-wb", "audio/mp3",
				"audio/mp4", "audio/mmf", "audio/x-tone-seq", "audio/mid", "audio/x-mid",
				"audio/sp-midi", "audio/x-sp-midi", "audio/wave", "audio/vnd.wave",
				"audio/x-mp3", "audio/mpeg3", "audio/x-mpeg"};
	}

	public static String[] getSupportedProtocols(String str) {
		return new String[]{"device", "file", "http", "resource"};
	}

	public static TimeBase getSystemTimeBase() {
		return DEFAULT_TIMEBASE;
	}

	public synchronized static void playTone(int note, int duration, int volume)
			throws MediaException {
		ToneManager.getInstance().playTone(note, duration, volume);
	}

	static {
		SynthPluginFactory.loadPlugins(PLUGINS);
	}
}
