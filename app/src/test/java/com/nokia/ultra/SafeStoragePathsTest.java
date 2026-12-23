package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class SafeStoragePathsTest {
  @Rule public TemporaryFolder temporary = new TemporaryFolder();

  @Test public void trustedAndroidRootAliasesPermitPlainDescendantsOnly() throws Exception {
    for (String layout : new String[] {"data/data", "data/user/0", "storage/emulated/0"}) {
      File real = temporary.newFolder();
      File alias = new File(temporary.newFolder(), layout);
      assertTrue(alias.getParentFile().mkdirs());
      Files.createSymbolicLink(alias.toPath(), real.toPath());
      File drive = new File(alias, "com.nokia.ultra/files/eka/data/drives/rh-29/e");
      assertTrue(drive.mkdirs());
      File normalized = SafeStoragePaths.normalizeUnder(alias, drive);
      assertEquals(drive.getCanonicalFile(), normalized);
      File game = new File(normalized, "System/apps/Game");
      assertTrue(game.mkdirs());
      assertEquals(game, SafeStoragePaths.child(normalized, game));
      File link = new File(drive, "System/internal");
      Files.createSymbolicLink(link.toPath(), game.toPath());
      try {
        SafeStoragePaths.normalizeUnder(alias, link);
        fail("Accepted a child alias merely because its target remained inside the root");
      } catch (IOException expected) { }
    }
  }

  @Test public void registrationResourceFileSymlinksAreRejectedEvenInsideAppsDirectory() throws Exception {
    File root = temporary.newFolder("rom-drive");
    File apps = new File(root, "PRIVATE/10003A3F/IMPORT/APPS");
    assertTrue(apps.mkdirs());
    File outside = temporary.newFolder("rsc-source");
    File source = new File(outside, "calendar.rsc");
    assertTrue(source.createNewFile());
    File link = new File(apps, "calendar.rsc");
    Files.createSymbolicLink(link.toPath(), source.toPath());
    try {
      SafeStoragePaths.child(apps, link);
      fail("Accepted a linked .rsc file below the registration directory");
    } catch (IOException expected) { }
  }

  @Test public void selectedRootLinksAreNotImplicitlyTrusted() throws Exception {
    File real = temporary.newFolder("real");
    File link = new File(temporary.getRoot(), "selected");
    Files.createSymbolicLink(link.toPath(), real.toPath());
    try {
      SafeStoragePaths.normalize(link);
      fail("Selected root symlink became a trusted OS alias");
    } catch (IOException expected) { }
  }

  @Test public void rejectsEscapingSiblingAndTraversalEvenWhenCanonicalTargetIsInside() throws Exception {
    File root = temporary.newFolder("root");
    for (File path : new File[] {new File(root, "../escape"), new File(root, "child/../inside"),
        new File(temporary.getRoot(), "root-sibling/file")}) {
      try {
        SafeStoragePaths.child(root, path);
        fail("Accepted unsafe child " + path);
      } catch (IOException expected) { }
    }
    File outside = temporary.newFolder("outside");
    File link = new File(root, "linked-outside");
    Files.createSymbolicLink(link.toPath(), outside.toPath());
    try {
      SafeStoragePaths.child(root, new File(link, "payload.sis"));
      fail("Accepted a guest path escaping through a symbolic link");
    } catch (IOException expected) { }
  }
}
