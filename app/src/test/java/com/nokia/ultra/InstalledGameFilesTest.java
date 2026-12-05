package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class InstalledGameFilesTest {
  @Rule public TemporaryFolder temporary = new TemporaryFolder();

  private File put(File root, String path) throws IOException {
    File file = new File(root, path);
    Files.createDirectories(file.getParentFile().toPath());
    Files.write(file.toPath(), "keep".getBytes(StandardCharsets.UTF_8));
    return file;
  }

  private void rejected(File root, File target) throws Exception {
    try {
      InstalledGameFiles.deleteJavaPackage(root, target.getPath());
      fail("Expected unsafe package path to be refused");
    } catch (IOException expected) {
      assertNotNull(expected.getMessage());
    }
  }

  @Test public void onlyInstalledJavaAndSisRowsAreUninstallable() {
    assertTrue(InstalledGameFiles.isInstalledGame("java:/private/converted/Game"));
    assertTrue(InstalledGameFiles.isInstalledGame("sis:-2023406815"));
    for (String key : new String[] {null, "", "java:", "sis:", "snake", "files", "/game.jar"})
      assertFalse(InstalledGameFiles.isInstalledGame(key));
  }

  @Test public void deletesOnePackageSettingsAndRecordStoresAndPreservesOtherGames() throws Exception {
    File root = temporary.newFolder("j2me");
    File packageFile = put(root, "converted/Game/classes.dex");
    File config = put(root, "configs/Game/config.json");
    File save = put(root, "data/Game/rms/score");
    File sibling = put(root, "converted/GameTwo/classes.dex");
    File siblingSave = put(root, "data/GameTwo/rms/score");
    File source = put(root, "downloads/Game.jar");
    InstalledGameFiles.deleteJavaPackage(root, packageFile.getParent());
    assertFalse(packageFile.getParentFile().exists());
    assertFalse(config.getParentFile().exists());
    assertFalse(new File(root, "data/Game").exists());
    assertTrue(sibling.isFile());
    assertTrue(siblingSave.isFile());
    assertTrue(source.isFile());
  }

  @Test public void acceptsMissingSaveFoldersAndAlreadyRemovedPackage() throws Exception {
    File root = temporary.newFolder("j2me");
    File target = put(root, "converted/Game/classes.dex").getParentFile();
    InstalledGameFiles.deleteJavaPackage(root, target.getPath());
    InstalledGameFiles.deleteJavaPackage(root, target.getPath());
    assertFalse(target.exists());
  }

  @Test public void refusesRootSiblingNestedAndExternalPathsBeforeDeleting() throws Exception {
    File root = temporary.newFolder("j2me");
    File game = put(root, "converted/Game/classes.dex");
    File outside = put(temporary.getRoot(), "outside/Game/classes.dex");
    rejected(root, root);
    rejected(root, new File(root, "converted"));
    rejected(root, new File(root, "configs/Game"));
    rejected(root, new File(root, "converted/Game/sub"));
    rejected(root, new File(root, "converted/../../outside/Game"));
    rejected(root, outside.getParentFile());
    assertTrue(game.isFile());
    assertTrue(outside.isFile());
  }

  @Test public void refusesPackageSymlinkAndKeepsItsTarget() throws Exception {
    File root = temporary.newFolder("j2me");
    File outside = put(temporary.getRoot(), "outside/Game/classes.dex");
    Files.createDirectories(new File(root, "converted").toPath());
    File link = new File(root, "converted/Game");
    Files.createSymbolicLink(link.toPath(), outside.getParentFile().toPath());
    rejected(root, link);
    assertTrue(outside.isFile());
  }

  @Test public void preflightsAllFoldersBeforeRemovingPackageWithUnsafeSaveLink() throws Exception {
    File root = temporary.newFolder("j2me");
    File game = put(root, "converted/Game/classes.dex");
    File save = put(root, "data/Game/rms/score");
    File outside = put(temporary.getRoot(), "outside/important");
    Files.createSymbolicLink(new File(save.getParentFile(), "external").toPath(), outside.toPath());
    rejected(root, game.getParentFile());
    assertTrue(game.isFile());
    assertTrue(save.isFile());
    assertTrue(outside.isFile());
  }

  @Test public void refusesLinkedDataRootBeforeRemovingPackage() throws Exception {
    File root = temporary.newFolder("j2me");
    File game = put(root, "converted/Game/classes.dex");
    File outside = temporary.newFolder("outside");
    Files.createSymbolicLink(new File(root, "data").toPath(), outside.toPath());
    rejected(root, game.getParentFile());
    assertTrue(game.isFile());
  }
}
