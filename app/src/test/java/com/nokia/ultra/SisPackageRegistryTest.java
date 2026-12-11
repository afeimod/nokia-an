package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Real binary fixtures for EKA registry.cpp / des.h, without Android or JNI dependencies. */
public final class SisPackageRegistryTest {
  private static final int PACKAGE = 0xf1234567;
  private static final int APP = 0xe1234567;
  private static final int OTHER_APP = 0x81234567;
  @Rule public final TemporaryFolder temporary = new TemporaryFolder();

  @Test public void sidProvesOwnerEvenWhenPackageUidDiffersAndTokenSidsAreEmpty() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "Game 安装包",
        desc("c:\\sys\\bin\\game.exe", APP), desc("e:\\system\\apps\\helper.app", OTHER_APP));
    store(root, fixture);
    SisPackageRegistry.Plan plan = inspect(root, APP, fixture);
    assertEquals(1, plan.packages.size());
    assertEquals(PACKAGE, plan.packages.get(0).uid);
    assertEquals(0, plan.packages.get(0).index);
    assertEquals(fixture.name, plan.packages.get(0).name);
    assertEquals(2, plan.ownedAppUids.size());
    assertTrue(plan.ownedAppUids.contains(unsigned(APP)));
    assertTrue(plan.ownedAppUids.contains(unsigned(OTHER_APP)));
    assertFalse(plan.ownedAppUids.contains(unsigned(PACKAGE)));
    try { plan.packages.clear(); fail("mutable plan packages"); }
    catch (UnsupportedOperationException expected) { }
    try { plan.ownedAppUids.add(1L); fail("mutable app identities"); }
    catch (UnsupportedOperationException expected) { }
  }

  @Test public void tokenSidsAndMatchingPackageUidNeverEstablishOwnership() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(APP, 0, "Not the game", desc("c:/sys/bin/other.exe", OTHER_APP));
    fixture.tokenSid = APP;
    store(root, fixture);
    expectFailure(() -> inspect(root, APP, fixture));
  }

  @Test public void sidlessExeUsesOnlyListedDriveSafeTargetAndUid3() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 7, "Legacy", desc("E:\\System\\Apps\\Game\\GAME.EXE", 0));
    store(root, fixture);
    write(new File(root, "data/drives/e/system/apps/game/game.exe"), executable(0x1000007a, APP));
    SisPackageRegistry.Plan plan = inspect(root, APP, fixture);
    assertEquals(PACKAGE, plan.packages.get(0).uid);
    assertEquals(7, plan.packages.get(0).index);
    assertEquals(Collections.singleton(unsigned(APP)), plan.ownedAppUids);
  }

  @Test public void sidlessAppDllAndMultipleExecutableUid3sAreSupported() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "SIS v1",
        desc("c:/system/apps/game/game.app", 0), desc("c:/system/apps/game/helper.exe", 0));
    store(root, fixture);
    write(new File(root, "data/drives/c/system/apps/game/game.app"), executable(0x10000079, APP));
    write(new File(root, "data/drives/c/system/apps/game/helper.exe"), executable(0x1000007a, OTHER_APP));
    assertEquals(2, inspect(root, APP, fixture).ownedAppUids.size());
  }

  @Test public void doesNotSearchUnlistedExecutablesOrMatchOtherHeaderUidSlots() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "Declared only", desc("c:/sys/bin/listed.exe", 0));
    store(root, fixture);
    write(new File(root, "data/drives/c/sys/bin/unlisted.exe"), executable(0x1000007a, APP));
    byte[] listed = executable(0x1000007a, OTHER_APP);
    putInt(listed, 4, APP);
    putInt(listed, 12, checksum(listed));
    write(new File(root, "data/drives/c/sys/bin/listed.exe"), listed);
    expectFailure(() -> inspect(root, APP, fixture));
  }

  @Test public void rejectsInvalidExecutableSignaturesChecksumsAndTruncation() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "Header", desc("c:/sys/bin/game.exe", 0));
    store(root, fixture);
    File exe = new File(root, "data/drives/c/sys/bin/game.exe");
    byte[] valid = executable(0x1000007a, APP);
    for (int length = 0; length < 20; length++) {
      write(exe, Arrays.copyOf(valid, length));
      expectFailure(() -> inspect(root, APP, fixture));
    }
    for (int offset : new int[] {0, 8, 12, 16, 17, 18, 19}) {
      byte[] malformed = valid.clone();
      malformed[offset] ^= 1;
      write(exe, malformed);
      expectFailure(() -> inspect(root, APP, fixture));
    }
    write(exe, executable(0x1000007a, 0));
    expectFailure(() -> inspect(root, APP, fixture));
  }

  @Test public void sidlessNonExecutableFileIsNeverReadAsAnApp() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "Data", desc("c:/data/looks-like-e32.dat", 0));
    store(root, fixture);
    write(new File(root, "data/drives/c/data/looks-like-e32.dat"), executable(0x1000007a, APP));
    expectFailure(() -> inspect(root, APP, fixture));
  }

  @Test public void validatesRegistryUidIndexAndNativeNameRatherThanTrustingPath() throws Exception {
    File root = temporary.newFolder();
    Fixture correct = basic();
    Fixture wrongUid = new Fixture(PACKAGE + 1, 0, correct.name, correct.files);
    storeAs(root, correct, wrongUid.bytes());
    expectFailure(() -> inspect(root, APP, correct));
    Fixture wrongIndex = new Fixture(PACKAGE, 1, correct.name, correct.files);
    storeAs(root, correct, wrongIndex.bytes());
    expectFailure(() -> inspect(root, APP, correct));
    Fixture wrongName = new Fixture(PACKAGE, 0, "Different native snapshot", correct.files);
    storeAs(root, correct, wrongName.bytes());
    expectFailure(() -> inspect(root, APP, correct));
  }

  @Test public void missingStaleOrDuplicateNativeSnapshotsFailClosed() throws Exception {
    File root = temporary.newFolder();
    Fixture first = basic();
    expectFailure(() -> inspect(root, APP, first));
    store(root, first);
    Fixture second = new Fixture(PACKAGE + 1, 0, "Other", desc("c:/sys/bin/other.exe", OTHER_APP));
    store(root, second);
    expectFailure(() -> inspect(root, APP, first)); // a disk-removable package is missing from native
    expectFailure(() -> SisPackageRegistry.inspect(root, APP, triples(first, first)));
    expectFailure(() -> SisPackageRegistry.inspect(root, 0, triples(first, second)));
  }

  @Test public void everyTruncatedRegistryPrefixFailsIncludingAfterFileDescriptions() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = basic();
    byte[] valid = fixture.bytes();
    for (int length = 0; length < valid.length; length++) {
      storeAs(root, fixture, Arrays.copyOf(valid, length));
      try { inspect(root, APP, fixture); fail("Accepted truncated prefix " + length); }
      catch (IOException expected) { }
    }
    storeAs(root, fixture, valid);
    assertEquals(1, inspect(root, APP, fixture).packages.size());
  }

  @Test public void malformedCountsDescriptorCommandsAndTrailingBytesFailClosed() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = basic();
    byte[] valid = fixture.bytes();
    byte[] badCount = valid.clone();
    putInt(badCount, fixture.fileCountOffset, -1);
    storeAs(root, fixture, badCount);
    expectFailure(() -> inspect(root, APP, fixture));
    byte[] badCardinality = valid.clone();
    badCardinality[4] = 3; // unsupported 4-byte cardinality / native reader mismatch
    storeAs(root, fixture, badCardinality);
    expectFailure(() -> inspect(root, APP, fixture));
    byte[] badCommand = valid.clone();
    badCommand[5] = 0x0c; // reserved single-byte SCSU command
    storeAs(root, fixture, badCommand);
    expectFailure(() -> inspect(root, APP, fixture));
    storeAs(root, fixture, Arrays.copyOf(valid, valid.length + 1));
    expectFailure(() -> inspect(root, APP, fixture));
    fixture.major = 6;
    store(root, fixture);
    expectFailure(() -> inspect(root, APP, fixture));
  }

  @Test public void bothSupportedVersionsSkipAllVariableFieldsWithExactWidths() throws Exception {
    File root = temporary.newFolder();
    for (int minor : new int[] {3, 4}) {
      Fixture fixture = basic();
      fixture.minor = minor;
      fixture.rich = true;
      store(root, fixture);
      assertTrue(inspect(root, APP, fixture).ownedAppUids.contains(unsigned(APP)));
    }
  }

  @Test public void scsuWindowStateCommandsAndUnicodeModeConsumeExactlyDeclaredUnits() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "AЖ中가\ud800\udc00",
        desc("c:/sys/bin/game.exe", APP));
    fixture.nameEncoding = new byte[] {
        'A', 0x12, (byte) 0x96, // SC2: default Cyrillic 0x400 + 0x16
        0x0e, 0x4e, 0x2d, // SQU: 中
        0x0f, (byte) 0xac, 0x00, // SCU: 가
        (byte) 0xf0, (byte) 0xd8, 0x00, // UQU: high surrogate
        (byte) 0xdc, 0x00 // unicode direct low surrogate
    };
    store(root, fixture);
    assertEquals(fixture.name, inspect(root, APP, fixture).packages.get(0).name);
  }

  @Test public void nativeExpansionWindowUses1000AndCanProduceSurrogatePairs() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "\u1000", desc("c:/sys/bin/game.exe", APP));
    fixture.nameEncoding = new byte[] {0x0b, 0, 0, (byte) 0x80};
    store(root, fixture);
    assertEquals("\u1000", inspect(root, APP, fixture).packages.get(0).name);
    fixture = new Fixture(PACKAGE, 0, "\ud800\udc00", desc("c:/sys/bin/game.exe", APP));
    fixture.nameEncoding = new byte[] {0x0b, 1, (byte) 0xe0, (byte) 0x80}; // 0x1000+0x80*480
    store(root, fixture);
    assertEquals(fixture.name, inspect(root, APP, fixture).packages.get(0).name);
  }

  @Test public void scsuStaticQuotesDefinitionsAndStateResetWork() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "\u2101\u00e0\u00c0\u0250\u0401",
        desc("c:/sys/bin/game.exe", APP));
    fixture.nameEncoding = new byte[] {
        7, 1, // SQ6 static 0x2100
        1, (byte) 0xe0, // SQ0 dynamic default Latin-1
        0x18, (byte) 0xf9, (byte) 0x80, // SD0 special 0xc0
        0x0f, (byte) 0xe8, (byte) 0xfa, (byte) 0x80, // UD0 special 0x250
        0x19, 8, (byte) 0x81 // SD1 base0x400
    };
    store(root, fixture); // next vendor descriptor uses default Latin-1, not last name window
    assertEquals(fixture.name, inspect(root, APP, fixture).packages.get(0).name);
  }

  @Test public void rawUtf16AndTwoByteCardinalityAreSupported() throws Exception {
    File root = temporary.newFolder();
    char[] chars = new char[80];
    Arrays.fill(chars, '\u4e2d');
    Fixture fixture = new Fixture(PACKAGE, 0, new String(chars), desc("c:/sys/bin/game.exe", APP));
    fixture.rawName = true;
    store(root, fixture);
    assertEquals(fixture.name, inspect(root, APP, fixture).packages.get(0).name);
    fixture.rawName = false;
    store(root, fixture);
    assertEquals(fixture.name, inspect(root, APP, fixture).packages.get(0).name);
  }

  @Test public void scsuRejectsReservedWindowsAndOutputPastDeclaredUnits() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = basic();
    for (byte[] malformed : new byte[][] {
        {0x18, 0}, {0x0f, (byte) 0xf2}, {0x0b, 1, (byte) 0xe0, (byte) 0x80}
    }) {
      fixture.name = "G";
      fixture.nameEncoding = malformed;
      store(root, fixture);
      expectFailure(() -> inspect(root, APP, fixture));
    }
  }

  @Test public void unsafeGuestPathsFailWithoutUsingFallbackOrUidGuesses() throws Exception {
    File root = temporary.newFolder();
    for (String target : new String[] {
        "../game.exe", "/tmp/game.exe", "c:game.exe", "c:/../game.exe", "c:/sys/../game.exe",
        "c:/sys/../game.exe", "c://sys/bin/game.exe", "c:/sys/bin/",
        "c:/sys/bin/game\u0000.exe"
    }) {
      Fixture fixture = new Fixture(PACKAGE, 0, "Unsafe", desc(target, APP));
      store(root, fixture);
      expectFailure(() -> inspect(root, APP, fixture));
    }
  }

  @Test public void ignoresRomTargetsBeforeWritablePathValidationLikeEkaUninstaller() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "User package",
        desc("c:/sys/bin/game.exe", APP),
        desc("z:\\resource\\\\nsmlemaildatastoreformat.r*", 0));
    store(root, fixture);
    File rom = new File(root, "data/drives/z/resource/nsmlemaildatastoreformat.r*");
    write(rom, new byte[] {9});
    SisPackageRegistry.Plan plan = inspect(root, APP, fixture);
    assertEquals(1, plan.packages.size());
    assertEquals(PACKAGE, plan.packages.get(0).uid);
    Files.delete(registryFile(root, fixture).toPath());
    plan.completeRemoval(new String[0]);
    assertTrue("read-only ROM resource remains untouched", rom.isFile());
  }

  @Test public void acceptsAndCanonicalizesDotComponentsAsTheGuestFilesystemDoes() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "Dot component", desc("c:/system/./apps/game.exe", APP));
    store(root, fixture);
    SisPackageRegistry.Plan plan = inspect(root, APP, fixture);
    assertEquals(PACKAGE, plan.packages.get(0).uid);
    assertEquals(1, plan.packages.size());
  }

  @Test public void acceptsSymbianLegalPunctuationInInstalledTargetNames() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "Punctuation", desc("c:/sys/bin/Game ?!*+@()[],;=.exe", APP));
    store(root, fixture);
    assertEquals(PACKAGE, inspect(root, APP, fixture).packages.get(0).uid);
  }

  @Test public void rejectsSymlinkEscapeAndCaseAmbiguityForListedFallback() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "Safe mapping", desc("c:/sys/bin/game.exe", 0));
    store(root, fixture);
    File outside = temporary.newFolder();
    write(new File(outside, "game.exe"), executable(0x1000007a, APP));
    File sys = new File(root, "data/drives/c/sys");
    Files.createSymbolicLink(new File(sys, "bin").toPath(), outside.toPath());
    expectFailure(() -> inspect(root, APP, fixture));
    Files.delete(new File(sys, "bin").toPath());
    write(new File(sys, "bin/game.exe"), executable(0x1000007a, APP));
    write(new File(sys, "bin/GAME.EXE"), executable(0x1000007a, APP));
    expectFailure(() -> inspect(root, APP, fixture));
  }

  @Test public void readOnlyAndRomPackagesCannotBeReturnedEvenWithNativeTriples() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = basic();
    fixture.removable = false;
    store(root, fixture);
    expectFailure(() -> inspect(root, APP, fixture));
    fixture.removable = true;
    fixture.inRom = 1;
    store(root, fixture);
    expectFailure(() -> inspect(root, APP, fixture));
    fixture.inRom = 0;
    fixture.files = new Desc[] {desc("z:/sys/bin/game.exe", APP)};
    store(root, fixture);
    expectFailure(() -> inspect(root, APP, fixture));
  }

  @Test public void normalizesHistoricalUninitializedRomFlagLikeNative() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = basic();
    fixture.inRom = 0xdeadbeef;
    store(root, fixture);
    assertEquals(1, inspect(root, APP, fixture).packages.size());
  }

  @Test public void absentFromNativeRemovableWhitelistCannotBecomeAnOwner() throws Exception {
    File root = temporary.newFolder();
    Fixture nonremovable = basic();
    nonremovable.removable = false;
    Fixture allowed = new Fixture(PACKAGE + 1, 0, "Allowed", desc("c:/sys/bin/other.exe", OTHER_APP));
    store(root, nonremovable);
    store(root, allowed);
    expectFailure(() -> inspect(root, APP, allowed));
  }

  @Test public void nonInstalledTextAndFilenullSidsDoNotProveOwnership() throws Exception {
    File root = temporary.newFolder();
    for (int operation : new int[] {2, 4, 8}) {
      Fixture fixture = new Fixture(PACKAGE, 0, "Not installed",
          new Desc("c:/sys/bin/game.exe", APP, operation));
      store(root, fixture);
      expectFailure(() -> inspect(root, APP, fixture));
    }
  }

  @Test public void multipleSidOrSidlessUid3OwnersAreAmbiguous() throws Exception {
    File root = temporary.newFolder();
    Fixture first = basic();
    Fixture second = new Fixture(PACKAGE + 1, 0, "Second", desc("c:/sys/bin/second.exe", APP));
    store(root, first);
    store(root, second);
    expectFailure(() -> inspect(root, APP, first, second));
    second.files = new Desc[] {desc("c:/sys/bin/second.exe", 0)};
    store(root, second);
    write(new File(root, "data/drives/c/sys/bin/second.exe"), executable(0x1000007a, APP));
    expectFailure(() -> inspect(root, APP, first, second));
  }

  @Test public void nonRemovablePackagesParticipateInSharedTargetAndSidChecks() throws Exception {
    File root = temporary.newFolder();
    Fixture owner = basic();
    Fixture other = new Fixture(PACKAGE + 1, 0, "ROM registered app",
        desc("C:\\SYS\\BIN\\GAME.EXE", OTHER_APP));
    other.removable = false;
    store(root, owner);
    store(root, other);
    expectFailure(() -> inspect(root, APP, owner));
    other.files = new Desc[] {desc("c:/sys/bin/unrelated.exe", APP)};
    store(root, other);
    expectFailure(() -> inspect(root, APP, owner));
  }

  @Test public void filenullCannotDeleteAnotherPackagesInstalledFile() throws Exception {
    File root = temporary.newFolder();
    Fixture owner = new Fixture(PACKAGE, 0, "Owner", desc("c:/sys/bin/game.exe", APP),
        new Desc("c:/data/other-game.dat", 0, 8));
    Fixture other = new Fixture(PACKAGE + 1, 0, "Other", desc("c:/data/other-game.dat", 0));
    other.removable = false;
    store(root, owner);
    store(root, other);
    expectFailure(() -> inspect(root, APP, owner));
  }

  @Test public void cannotRecursivelyRemoveAnotherPackagesPrivateDirectory() throws Exception {
    File root = temporary.newFolder();
    Fixture owner = basic();
    Fixture other = new Fixture(PACKAGE + 1, 0, "Other",
        desc(String.format(Locale.ROOT, "e:/private/%08x/other-game.dat", APP), 0));
    other.removable = false;
    store(root, owner);
    store(root, other);
    expectFailure(() -> inspect(root, APP, owner));
  }

  @Test public void augmentationFamiliesAndEmbeddedRecursionAreExplicitlyUnsupported() throws Exception {
    File root = temporary.newFolder();
    Fixture owner = basic();
    Fixture sibling = new Fixture(PACKAGE, 1, "Augmentation", desc("c:/data/patch.dat", 0));
    sibling.installType = 1;
    store(root, owner);
    store(root, sibling);
    expectFailure(() -> inspect(root, APP, owner, sibling));
    Files.delete(registryFile(root, sibling).toPath());
    owner.installType = 1;
    store(root, owner);
    expectFailure(() -> inspect(root, APP, owner));
    owner.installType = 0;
    owner.embedded = new Fixture(PACKAGE + 1, 0, "Embedded");
    store(root, owner);
    expectFailure(() -> inspect(root, APP, owner));
  }

  @Test public void embeddedNonRemovableParentIsAlsoDetected() throws Exception {
    File root = temporary.newFolder();
    Fixture owner = basic();
    Fixture parent = new Fixture(PACKAGE + 1, 0, "Parent", desc("c:/data/parent.dat", 0));
    parent.embedded = owner;
    parent.removable = false;
    store(root, owner);
    store(root, parent);
    expectFailure(() -> inspect(root, APP, owner));
  }

  @Test public void validatesCompleteNativeTriplesAndUnsignedUidBitPatterns() throws Exception {
    String[] valid = {"4045620583", "2147483647", "Name"};
    SisPackageRegistry.validatePackageList(valid);
    assertTrue(SisPackageRegistry.containsPackage(valid, PACKAGE, Integer.MAX_VALUE));
    assertFalse(SisPackageRegistry.containsPackage(valid, PACKAGE, 0));
    assertFalse(SisPackageRegistry.containsPackage(new String[0], PACKAGE, 0));
    for (String[] invalid : new String[][] {
        null, {"1"}, {"1", "0"}, {null, "0", "x"}, {"1", null, "x"}, {"1", "0", null},
        {"-1", "0", "x"}, {"+1", "0", "x"}, {" 1", "0", "x"}, {"0x1", "0", "x"},
        {"4294967296", "0", "x"}, {"1", "2147483648", "x"}, {"1", "-1", "x"},
        {"1", "0", "x", "1", "0", "x"}, {"1", "0", "x", "bad", "0", "y"}
    }) {
      expectFailure(() -> SisPackageRegistry.validatePackageList(invalid));
      expectFailure(() -> SisPackageRegistry.containsPackage(invalid, 1, 0));
    }
  }

  @Test public void verifyRemovedChecksListedTargetsAndFilenullWithoutDeletingAnything() throws Exception {
    File root = temporary.newFolder();
    Fixture fixture = new Fixture(PACKAGE, 0, "Owner", desc("c:/sys/bin/game.exe", APP),
        new Desc("e:/data/delete-on-uninstall.dat", 0, 8), desc("z:/sys/bin/rom.exe", OTHER_APP),
        desc("c:/data/already-absent.dat", 0));
    store(root, fixture);
    File exe = new File(root, "data/drives/c/sys/bin/game.exe");
    File filenull = new File(root, "data/drives/e/data/delete-on-uninstall.dat");
    File rom = new File(root, "data/drives/z/sys/bin/rom.exe");
    File absent = new File(root, "data/drives/c/data/already-absent.dat");
    write(exe, executable(0x1000007a, APP));
    write(filenull, new byte[] {1});
    write(rom, executable(0x1000007a, OTHER_APP));
    SisPackageRegistry.Plan plan = inspect(root, APP, fixture);
    expectFailure(() -> plan.verifyRemoved());
    assertTrue(exe.exists());
    assertTrue(filenull.exists());
    Files.delete(exe.toPath());
    expectFailure(() -> plan.verifyRemoved());
    Files.delete(filenull.toPath());
    plan.verifyRemoved();
    assertTrue(rom.exists());
    // Even an initially absent path was pre-resolved; late appearance cannot imply success.
    write(absent, new byte[] {2});
    expectFailure(() -> plan.verifyRemoved());
    Files.delete(absent.toPath());
    plan.verifyRemoved();
  }

  @Test public void romSidsProtectSharedWritablePrivateDataDespiteDifferentExecutableNames()
      throws Exception {
    File root = temporary.newFolder();
    Fixture owner = basic();
    Fixture rom = new Fixture(PACKAGE + 1, 0, "ROM app", desc("z:/sys/bin/different.exe", APP));
    rom.inRom = 1;
    rom.removable = false;
    store(root, owner);
    store(root, rom);
    expectFailure(() -> inspect(root, APP, owner));
  }

  @Test public void cardUninstallUsesUidNotCaptionAndRemovesWholeMixedCaseDirectory() throws Exception {
    File root = temporary.newFolder();
    File game = new File(root, "data/drives/e/sYsTeM/aPpS/6R48");
    File aif = new File(game, "6r48.AIF");
    write(aif, aif(APP));
    write(new File(game, "6R48.APP"), new byte[] {1});
    write(new File(game, "save/score.dat"), new byte[] {2});
    File sibling = new File(root, "data/drives/e/sYsTeM/aPpS/Other/Other.AIF");
    File library = new File(root, "data/drives/e/sYsTeM/libs/shared.dll");
    File rom = new File(root, "data/drives/z/rh-29/System/Apps/Game/Game.AIF");
    write(sibling, aif(OTHER_APP)); write(library, new byte[] {3}); write(rom, aif(APP));
    SisPackageRegistry.Plan plan = removal(root, APP);
    assertTrue(plan.packages.isEmpty());
    assertEquals(Collections.singleton(unsigned(APP)), plan.ownedAppUids);
    expectFailure(plan::verifyRemoved);
    plan.completeRemoval(new String[0]);
    plan.verifyRemoved();
    assertFalse(game.exists());
    assertTrue(sibling.isFile()); assertTrue(library.isFile()); assertTrue(rom.isFile());
  }

  @Test public void orphanedAifRemnantCanBeRemovedAfterOldUninstallDeletedAppAndRegistry() throws Exception {
    File root = temporary.newFolder();
    File aif = new File(root, "data/drives/e/System/Apps/RandomFolder/RandomFolder.aif");
    write(aif, aif(APP));
    SisPackageRegistry.Plan plan = removal(root, APP);
    plan.completeRemoval(new String[0]);
    assertFalse(aif.getParentFile().exists());
  }

  @Test public void appOnlyFallbackRequiresValidatedE32UidAndNeverUsesTheDirectoryName() throws Exception {
    File root = temporary.newFolder();
    File app = new File(root, "data/drives/e/System/Apps/unrelated-name/entry.APP");
    byte[] bytes = executable(0x10000079, APP);
    bytes[12] ^= 1;
    write(app, bytes);
    expectFailure(() -> removal(root, APP));
    write(app, executable(0x10000079, OTHER_APP));
    expectFailure(() -> removal(root, APP));
    write(app, executable(0x10000079, APP));
    removal(root, APP).completeRemoval(new String[0]);
    assertFalse(app.getParentFile().exists());
  }

  @Test public void duplicateUidDirectoriesAndMultipleAppUidsInOneDirectoryRefuseBeforeDeletion() throws Exception {
    File root = temporary.newFolder();
    File first = new File(root, "data/drives/c/system/apps/First/First.aif");
    File second = new File(root, "data/drives/e/system/apps/Second/Second.aif");
    write(first, aif(APP)); write(second, aif(APP));
    expectFailure(() -> removal(root, APP));
    assertTrue(first.isFile()); assertTrue(second.isFile());
    Files.delete(second.toPath());
    File shared = new File(first.getParentFile(), "Other.aif");
    write(shared, aif(OTHER_APP));
    expectFailure(() -> removal(root, APP));
    assertTrue(first.isFile()); assertTrue(shared.isFile());
  }

  @Test public void fallbackRefusesSharedPackageFilesAndNonremovableOwners() throws Exception {
    File root = temporary.newFolder();
    File aif = new File(root, "data/drives/e/system/apps/Game/Game.aif");
    write(aif, aif(APP));
    Fixture other = new Fixture(PACKAGE, 0, "Shared", desc("e:/system/apps/game/shared.dat", 0));
    other.removable = false;
    store(root, other);
    expectFailure(() -> removal(root, APP));
    other.files = new Desc[] {desc("e:/sys/bin/owner.exe", APP)};
    store(root, other);
    expectFailure(() -> removal(root, APP));
    assertTrue(aif.isFile());
  }

  @Test public void preflightsWholeApplicationTreeBeforeNativeCallIncludingInternalSymlinks() throws Exception {
    File root = temporary.newFolder();
    File aif = new File(root, "data/drives/e/system/apps/Game/Game.aif");
    write(aif, aif(APP));
    File outside = temporary.newFile();
    Files.createSymbolicLink(new File(aif.getParentFile(), "save-link").toPath(), outside.toPath());
    expectFailure(() -> removal(root, APP));
    assertTrue(aif.isFile()); assertTrue(outside.isFile());
  }

  @Test public void javaCompletionCleansPinnedCoreLeftoversAndUidMatchedRegistrations() throws Exception {
    File root = temporary.newFolder();
    Fixture owner = new Fixture(PACKAGE, 0, "Legacy package",
        new Desc("e:/system/apps/game/game.app", 0, 0),
        new Desc("e:/data/filenull.dat", 0, 8));
    store(root, owner);
    File app = new File(root, "data/drives/e/System/Apps/Game/Game.APP");
    File save = new File(app.getParentFile(), "Save/score.dat");
    File filenull = new File(root, "data/drives/e/data/filenull.dat");
    File registration = new File(root, "data/drives/c/Private/10003a3f/Import/Apps/different-name.RSC");
    File otherRegistration = new File(registration.getParentFile(), "other.R31");
    write(app, executable(0x10000079, APP));
    write(new File(app.getParentFile(), "Game.AIF"), aif(APP)); write(save, new byte[] {3});
    write(filenull, new byte[] {4}); write(registration, rsc(APP));
    write(otherRegistration, rsc(OTHER_APP));
    SisPackageRegistry.Plan plan = inspect(root, APP, owner);
    // Simulate the pinned void JNI removing ONLY its package registration.
    Files.delete(registryFile(root, owner).toPath());
    plan.completeRemoval(new String[0]);
    assertFalse(app.getParentFile().exists()); assertFalse(filenull.exists());
    assertFalse(registration.exists()); assertTrue(otherRegistration.isFile());
    plan.verifyRemoved();
  }

  @Test public void completionRequiresNativeAndDiskRegistryDisappearanceBeforeAnyJavaDeletion() throws Exception {
    File root = temporary.newFolder();
    Fixture owner = basic(); store(root, owner);
    File exe = new File(root, "data/drives/c/sys/bin/game.exe");
    write(exe, executable(0x1000007a, APP));
    SisPackageRegistry.Plan plan = inspect(root, APP, owner);
    expectFailure(() -> plan.completeRemoval(triples(owner)));
    expectFailure(() -> plan.completeRemoval(new String[0]));
    expectFailure(() -> plan.completeRemoval(new String[] {"bad"}));
    assertTrue(exe.isFile());
    Files.delete(registryFile(root, owner).toPath());
    plan.completeRemoval(new String[0]);
    assertFalse(exe.exists());
  }

  @Test public void completionRechecksSymlinksIntroducedAfterInspectionBeforeDeletingAnyTarget() throws Exception {
    File root = temporary.newFolder(); Fixture owner = basic(); store(root, owner);
    File exe = new File(root, "data/drives/c/sys/bin/game.exe");
    write(exe, executable(0x1000007a, APP));
    File registration = new File(root, "data/drives/c/private/10003a3f/apps/game.rsc");
    write(registration, rsc(APP));
    SisPackageRegistry.Plan plan = inspect(root, APP, owner);
    Files.delete(registryFile(root, owner).toPath());
    Files.delete(registration.toPath());
    File outside = temporary.newFile();
    Files.createSymbolicLink(registration.toPath(), outside.toPath());
    expectFailure(() -> plan.completeRemoval(new String[0]));
    assertTrue(exe.isFile()); assertTrue(outside.isFile());
  }

  @Test public void readOnlyPlanNeverReinterpretsRomOnlyAifAsAnUninstallableDirectory() throws Exception {
    File root = temporary.newFolder();
    File rom = new File(root, "data/drives/z/rh-29/system/apps/Game/Game.aif");
    write(rom, aif(APP));
    expectFailure(() -> removal(root, APP));
    assertTrue(rom.isFile());
  }

  @Test public void listedTargetsCannotBeDirectoriesOrLinksEvenToAnotherOwnedDrive() throws Exception {
    File root = temporary.newFolder(); Fixture owner = basic(); store(root, owner);
    File exe = new File(root, "data/drives/c/sys/bin/game.exe");
    assertTrue(exe.mkdirs());
    expectFailure(() -> inspect(root, APP, owner));
    Files.delete(exe.toPath());
    File other = new File(root, "data/drives/e/user-data"); write(other, new byte[] {1});
    Files.createSymbolicLink(exe.toPath(), other.toPath());
    expectFailure(() -> inspect(root, APP, owner));
    assertTrue(other.isFile());
  }

  @Test public void javaCompletionRemovesExclusivePrivateSidTreesThatNativeLeftBehind() throws Exception {
    File root = temporary.newFolder(); Fixture owner = basic(); store(root, owner);
    File saveC = new File(root, String.format(Locale.ROOT, "data/drives/c/private/%08x/save.dat", APP));
    File saveE = new File(root, String.format(Locale.ROOT, "data/drives/e/Private/%08X/sub/settings", APP));
    File other = new File(root, String.format(Locale.ROOT, "data/drives/e/Private/%08x/keep.dat", OTHER_APP));
    write(saveC, new byte[] {1}); write(saveE, new byte[] {2}); write(other, new byte[] {3});
    SisPackageRegistry.Plan plan = inspect(root, APP, owner);
    Files.delete(registryFile(root, owner).toPath());
    expectFailure(plan::verifyRemoved);
    plan.completeRemoval(new String[0]);
    assertFalse(saveC.getParentFile().exists());
    assertFalse(saveE.getParentFile().getParentFile().exists());
    assertTrue(other.isFile());
  }

  @Test public void javaCompletionPreservesPrivateDataOwnedBySameNameRomExecutable() throws Exception {
    File root = temporary.newFolder(); Fixture owner = basic(); store(root, owner);
    File save = new File(root, String.format(Locale.ROOT, "data/drives/c/private/%08x/save.dat", APP));
    File rom = new File(root, "data/drives/z/rm-409/sys/bin/game.exe");
    write(save, new byte[] {1}); write(rom, executable(0x1000007a, APP));
    SisPackageRegistry.Plan plan = inspect(root, APP, owner);
    Files.delete(registryFile(root, owner).toPath());
    plan.completeRemoval(new String[0]);
    assertTrue(save.isFile()); assertTrue(rom.isFile());
  }

  private static SisPackageRegistry.Plan removal(File root, int uid, Fixture... fixtures) throws IOException {
    return SisPackageRegistry.inspectRemovalDrives(new File(root, "data/drives"), uid, triples(fixtures));
  }

  private static byte[] aif(int uid) {
    byte[] header = new byte[12];
    putInt(header, 0, 0x10000037); putInt(header, 4, 0x10003a38); putInt(header, 8, uid);
    return header;
  }

  private static byte[] rsc(int uid) {
    byte[] header = new byte[12];
    header[0] = 0x6b; header[1] = 0x4a; putInt(header, 8, uid);
    return header;
  }

  private static Fixture basic() {
    return new Fixture(PACKAGE, 0, "Game", desc("c:/sys/bin/game.exe", APP));
  }

  private static Desc desc(String target, int sid) { return new Desc(target, sid, 1); }
  private static long unsigned(int value) { return value & 0xffffffffL; }
  private interface Throwing { void run() throws Exception; }
  private static void expectFailure(Throwing operation) throws Exception {
    try { operation.run(); fail("Expected a fail-closed IOException"); }
    catch (IOException expected) { }
  }

  private static SisPackageRegistry.Plan inspect(File root, int uid, Fixture... fixtures)
      throws IOException {
    return SisPackageRegistry.inspect(root, uid, triples(fixtures));
  }

  private static String[] triples(Fixture... fixtures) {
    String[] result = new String[fixtures.length * 3];
    int i = 0;
    for (Fixture fixture : fixtures) {
      result[i++] = Long.toString(unsigned(fixture.uid));
      result[i++] = Integer.toString(fixture.index);
      result[i++] = fixture.name;
    }
    return result;
  }

  private static File registryFile(File root, Fixture fixture) {
    return new File(root, String.format(Locale.ROOT,
        "data/drives/c/sys/install/sisregistry/%08x/%08x.reg", fixture.uid, fixture.index));
  }

  private static void store(File root, Fixture fixture) throws IOException {
    storeAs(root, fixture, fixture.bytes());
  }

  private static void storeAs(File root, Fixture path, byte[] bytes) throws IOException {
    write(registryFile(root, path), bytes);
  }

  private static void write(File file, byte[] bytes) throws IOException {
    File parent = file.getParentFile();
    if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create fixture directory");
    try (FileOutputStream output = new FileOutputStream(file)) { output.write(bytes); }
  }

  private static final class Desc {
    final String target;
    final int sid;
    final int operation;
    Desc(String target, int sid, int operation) {
      this.target = target; this.sid = sid; this.operation = operation;
    }
  }

  /** Construct actual native little-endian registry bytes, including every trailing field. */
  private static final class Fixture {
    final int uid;
    final int index;
    String name;
    Desc[] files;
    int major = 5, minor = 3, installType, inRom, tokenSid, fileCountOffset;
    boolean removable = true, rawName, rich;
    byte[] nameEncoding;
    Fixture embedded;
    Fixture(int uid, int index, String name, Desc... files) {
      this.uid = uid; this.index = index; this.name = name; this.files = files;
    }
    byte[] bytes() {
      Binary out = new Binary();
      packageFields(out);
      out.i32(1); out.i32(1); // drives, completely_present
      out.i32(tokenSid == 0 ? 0 : 1);
      if (tokenSid != 0) out.i32(tokenSid);
      out.i32(rich ? 1 : 0);
      if (rich) {
        out.i32(9); out.i32(8); out.i32(7); out.i32(6); // controller version, offset
        out.i32(1); out.blob(new byte[] {3, 2, 1});
      }
      for (int i = 0; i < 7; i++) out.i32(i + 1); // token version,language,drive,unused
      out.u16(major); out.u16(minor);
      out.unicode("Localized vendor 中");
      out.i32(installType); out.i32(inRom);
      for (int i = 0; i < 6; i++) out.i32(i); // four uint32 and timestamp uint64
      out.i32(rich ? 1 : 0);
      if (rich) for (int i = 0; i < 7; i++) out.i32(i + 99);
      out.i32(embedded == null ? 0 : 1);
      if (embedded != null) embedded.packageFields(out);
      out.i32(rich ? 1 : 0);
      if (rich) { out.i32(100); out.i32(200); }
      fileCountOffset = out.size();
      out.i32(files.length);
      for (Desc file : files) {
        out.unicode(file.target); out.unicode("application/octet-stream");
        out.i32(file.operation); out.i32(0); out.i32(1);
        out.blob(new byte[] {0x01, (byte) 0xff, (byte) 0x80});
        out.i32(1234); out.i32(0); // uncompressed_length uint64
        out.i32(0); out.i32(file.sid);
      }
      for (int i = 0; i < 9; i++) out.i32(i); // trust status exactly 36 bytes
      out.i32(rich ? 2 : 0);
      if (rich) { out.i32(5); out.i32(6); }
      out.i32(removable ? 1 : 0); out.i32(0);
      if (major > 5 || (major == 5 && minor >= 4)) {
        out.i32(rich ? 2 : 0);
        if (rich) { out.i32(1); out.i32(31); }
        out.i32(rich ? 1 : 0);
        if (rich) out.unicode("Localized game 中文");
        out.i32(rich ? 1 : 0);
        if (rich) out.unicode("Vendor");
      }
      return out.toByteArray();
    }
    void packageFields(Binary out) {
      out.i32(uid);
      if (rawName) {
        out.cardinality(name.length() * 2 + 1);
        for (int i = 0; i < name.length(); i++) out.u16(name.charAt(i));
      } else if (nameEncoding != null) {
        out.cardinality(name.length() * 2);
        out.write(nameEncoding, 0, nameEncoding.length);
      } else out.unicode(name);
      out.unicode("Vendor é");
      out.i32(index);
    }
  }

  private static final class Binary extends ByteArrayOutputStream {
    void i32(int value) { for (int i = 0; i < 4; i++) write(value >>> (i * 8)); }
    void u16(int value) { write(value); write(value >>> 8); }
    void cardinality(int value) {
      if (value < 128) write(value << 1);
      else if (value < 16384) u16((value << 2) | 1);
      else throw new AssertionError("oversized fixture descriptor");
    }
    void unicode(String value) {
      cardinality(value.length() * 2);
      for (int i = 0; i < value.length(); i++) {
        char ch = value.charAt(i);
        if (ch == 0 || ch == 9 || ch == 10 || ch == 13 || (ch >= 0x20 && ch <= 0x7f)) write(ch);
        else if (ch >= 0x80 && ch <= 0xff) write(ch); // default Latin-1 window
        else { write(0x0e); write(ch >>> 8); write(ch); }
      }
    }
    void blob(byte[] value) {
      cardinality(value.length * 2 + 1);
      write(value, 0, value.length);
    }
  }

  private static byte[] executable(int uid1, int uid3) {
    byte[] header = new byte[20];
    putInt(header, 0, uid1);
    putInt(header, 4, 0x100039ce);
    putInt(header, 8, uid3);
    putInt(header, 12, checksum(header));
    header[16] = 'E'; header[17] = 'P'; header[18] = 'O'; header[19] = 'C';
    return header;
  }

  private static void putInt(byte[] bytes, int offset, int value) {
    for (int i = 0; i < 4; i++) bytes[offset + i] = (byte) (value >>> (i * 8));
  }

  private static int checksum(byte[] header) {
    int result = 0;
    for (int parity = 0; parity < 2; parity++) {
      int crc = 0;
      for (int i = parity; i < 12; i += 2) {
        crc ^= (header[i] & 255) << 8;
        for (int bit = 0; bit < 8; bit++) {
          crc = ((crc << 1) ^ ((crc & 0x8000) == 0 ? 0 : 0x1021)) & 0xffff;
        }
      }
      result |= crc << (parity * 16);
    }
    return result;
  }
}
