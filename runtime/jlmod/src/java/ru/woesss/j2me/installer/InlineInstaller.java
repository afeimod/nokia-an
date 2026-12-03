package ru.woesss.j2me.installer;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.IOException;

import io.reactivex.Single;
import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.util.ConverterException;
import ru.playsoftware.j2meloader.util.FileUtils;
import javax.microedition.util.ContextHolder;

/** No-dialog MIDlet installer. Call {@link #install} from a worker thread. */
public final class InlineInstaller {
	private InlineInstaller() {}

	/**
	 * Installs a local JAR/JAD (or any Uri understood by ContentResolver) into JL-Mod's
	 * existing converted/configs/data directory layout below {@code workDir}.
	 * For JAD input, its referenced JAR must be available beside the JAD file.
	 *
	 * @param context host Application/Context used for cache and content URI access
	 * @param source source JAR/JAD Uri
	 * @param workDir private writable root for converted/, configs/, and data/
	 * @param replaceExisting replace an already installed MIDlet even if its version is older/equal
	 */
	public static Result install(Context context, Uri source, File workDir, boolean replaceExisting)
			throws IOException, ConverterException {
		if (context == null || source == null || workDir == null) throw new NullPointerException("context/source/workDir");
		ContextHolder.setAppContext(context.getApplicationContext() != null ? context.getApplicationContext() : context);
		Config.initializeInlineWorkDir(workDir);
		File sourceFile = FileUtils.getFileForUri(source);
		AppInstaller installer = new AppInstaller(sourceFile, source, null);
		final int inspected;
		try {
			inspected = Single.<Integer>create(installer::loadInfo).blockingGet();
		} catch (RuntimeException e) {
			throw unwrap(e);
		}
		if (inspected == AppInstaller.STATUS_UNMATCHED) {
			throw new ConverterException("JAD does not match its JAR");
		}
		if (inspected != AppInstaller.STATUS_NEW && !replaceExisting) {
			return result(false, inspected, installer);
		}
		final int status;
		try {
			status = Single.<Integer>create(installer::install).blockingGet();
		} catch (RuntimeException e) {
			throw unwrap(e);
		}
		return result(status == AppInstaller.STATUS_SUCCESS, status, installer);
	}

	private static Result result(boolean installed, int status, AppInstaller installer) {
		File dir = installer.getTargetDir();
		String path = dir == null ? null : dir.getAbsolutePath();
		ru.woesss.j2me.jar.Descriptor descriptor = installer.getNewDescriptor();
		String title = descriptor == null ? null : descriptor.getName();
		String vendor = descriptor == null ? null : descriptor.getVendor();
		String version = descriptor == null ? null : descriptor.getVersion();
		return new Result(installed, status, path, title, vendor, version);
	}

	private static ConverterException unwrap(RuntimeException error) throws IOException {
		Throwable cause = error.getCause();
		if (cause instanceof ConverterException) return (ConverterException) cause;
		if (cause instanceof IOException) throw (IOException) cause;
		if (cause != null) return new ConverterException(cause.getMessage() == null ? cause.toString() : cause.getMessage(), cause);
		return new ConverterException(error.getMessage() == null ? error.toString() : error.getMessage(), error);
	}

	/** Immutable install outcome. Status values are the AppInstaller STATUS_* constants. */
	public static final class Result {
		public final boolean installed;
		public final int status;
		public final String installedPath;
		public final String title;
		public final String vendor;
		public final String version;

		private Result(boolean installed, int status, String installedPath, String title, String vendor, String version) {
			this.installed = installed;
			this.status = status;
			this.installedPath = installedPath;
			this.title = title;
			this.vendor = vendor;
			this.version = version;
		}
	}
}
