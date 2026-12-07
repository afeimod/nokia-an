package com.nokia.ultra;

import static org.junit.Assert.*;
import java.io.*;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class MrpMythroadStoreTest {
  @Rule public TemporaryFolder temporary = new TemporaryFolder();
  private MrpPackageStore store() throws IOException { return new MrpPackageStore(temporary.getRoot()); }
  private String install(MrpPackageStore store, String name) throws Exception {
    byte[] data = new byte[272]; data[0]='M'; data[1]='R'; data[2]='P'; data[3]='G';
    put(data,4,264); put(data,8,272); put(data,12,240); put(data,240,16); put(data,260,272);
    data[68]=(byte)name.hashCode();
    return store.importPackage(new ByteArrayInputStream(data),name).id;
  }
  private static void put(byte[] data,int offset,int value) {
    for(int i=0;i<4;i++) data[offset+i]=(byte)(value >>> (8*i));
  }
  private static InputStream bytes(String value) { return new ByteArrayInputStream(value.getBytes()); }
  private interface Action { void run() throws Exception; }
  private static void rejected(Action action) throws Exception {
    try { action.run(); fail("Expected IOException"); } catch(IOException expected) { assertNotNull(expected.getMessage()); }
  }
  @Test public void importsBothTreeFormsAndPreservesBytesAndPerAppIsolation() throws Exception {
    MrpPackageStore store=store(); String first=install(store,"first.mrp"), second=install(store,"second.mrp");
    assertTrue(store.importMythroadResource(first,"mythroad/Data/Sprite.dat",bytes("image")));
    assertTrue(store.importMythroadResource(first,"Data/other.mrp",bytes("original-mrp")));
    assertTrue(store.importMythroadResource(second,"data/sprite.dat",bytes("other")));
    assertEquals("image",new String(Files.readAllBytes(new File(store.mythroadRoot(first),"Data/Sprite.dat").toPath())));
    assertEquals("other",new String(Files.readAllBytes(new File(store.mythroadRoot(second),"data/sprite.dat").toPath())));
    assertEquals(store.saveRoot(first),store.mythroadRoot(first).getParentFile());
  }
  @Test public void existingFileIsCaseInsensitiveAndDoesNotConsumeOrCloseStream() throws Exception {
    MrpPackageStore store=store(); String id=install(store,"sample.mrp");
    assertTrue(store.importMythroadResource(id,"Data/SAVE.dat",bytes("save")));
    InputStream unreadable=new InputStream() {
      public int read() { fail("Existing save must not consume input"); return -1; }
      public void close() { fail("Caller owns input"); }
    };
    assertFalse(store.importMythroadResource(id,"data/save.DAT",unreadable));
    assertEquals("save",new String(Files.readAllBytes(new File(store.mythroadRoot(id),"Data/SAVE.dat").toPath())));
  }
  @Test public void rejectsTraversalAbsoluteControlAndSymlinkPaths() throws Exception {
    MrpPackageStore store=store(); String id=install(store,"sample.mrp");
    for(String path:new String[]{"../escape","/abs","C:\\file","a/../b","a//b","a/./b","x\nfile","mythroad/../x",".nokia-mrp-import-x"})
      rejected(()->store.importMythroadResource(id,path,bytes("bad")));
    File outside=temporary.newFolder("outside");
    Files.createSymbolicLink(new File(store.mythroadRoot(id),"Link").toPath(),outside.toPath());
    rejected(()->store.importMythroadResource(id,"link/escape",bytes("bad")));
    assertEquals(0,outside.list().length);
  }
  @Test public void failedReadLeavesNoPartialFileOrTemporaryAndCallerOwnsStream() throws Exception {
    MrpPackageStore store=store(); String id=install(store,"sample.mrp");
    InputStream broken=new InputStream() {
      public int read() throws IOException { throw new IOException("disconnected"); }
      public void close() { fail("Caller owns input"); }
    };
    rejected(()->store.importMythroadResource(id,"Data/failed",broken));
    assertEquals(0,new File(store.mythroadRoot(id),"Data").list().length);
  }
  @Test public void enforcesWholeTreeQuotaBeforeCommit() throws Exception {
    MrpPackageStore store=store(); String id=install(store,"sample.mrp");
    File large=new File(store.mythroadRoot(id),"save.dat");
    try(RandomAccessFile file=new RandomAccessFile(large,"rw")) { file.setLength(MrpPackageStore.MAX_MYTHROAD_BYTES); }
    rejected(()->store.importMythroadResource(id,"overflow",bytes("x")));
    assertEquals(MrpPackageStore.MAX_MYTHROAD_BYTES,large.length());
    assertEquals(1,store.mythroadRoot(id).list().length);
  }
}
