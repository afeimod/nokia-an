import android.opengl.GLES20;
import javax.microedition.lcdui.graphics.*;

/** Counts real production orchestration calls; does not time or execute GPU shaders. */
public final class PresentationPerformanceTest {
  static int checks;
  static final float[] MATRIX = {1,0,0,0,0,-1,0,0,0,0,1,0,0,1,0,1};
  static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
  static void draw(PresentationPostProcessor pp, boolean changed, int texture, float[] matrix, int x, int width, int height) {
    pp.drawExternal(texture,240,320,matrix,x,9,width,height,changed);
  }
  static int calls(PresentationPostProcessor pp, boolean changed, int texture, float[] matrix, int x, int width, int height) {
    int previous=GLES20.draws.size(); draw(pp,changed,texture,matrix,x,width,height);
    return GLES20.draws.size()-previous;
  }
  static void retained(String key, int scale) {
    GLES20.reset();
    PresentationPolicy policy=new PresentationPolicy(key,scale);
    PresentationRenderPlan plan=PresentationRenderPlan.create(policy,240,320,720,960,4096);
    PresentationPostProcessor pp=new PresentationPostProcessor(policy,true);
    int full=calls(pp,true,42,MATRIX,7,720,960);
    check(full==plan.passes.length,"fresh complete chain "+key+"/"+scale);
    int allocations=GLES20.allocationCalls, queries=GLES20.attribQueries+GLES20.uniformQueries;
    long bytes=GLES20.allocatedBytes;
    for(int i=0;i<10;i++) check(calls(pp,false,42,MATRIX,7,720,960)==1,"retained output only");
    check(GLES20.allocatedBytes==bytes&&GLES20.allocationCalls==allocations,"no extra retained storage");
    check(GLES20.attribQueries+GLES20.uniformQueries==queries,"no repeated shader location queries");
    check(calls(pp,true,42,MATRIX,7,720,960)==full,"fresh buffer invalidates cache");
    float[] matrix=MATRIX.clone(); matrix[12]=.125f;
    check(calls(pp,false,42,matrix,7,720,960)==full,"producer transform invalidates cache");
    check(calls(pp,false,43,matrix,7,720,960)==full,"texture identity invalidates cache");
    check(calls(pp,false,43,matrix,8,720,960)==full,"physical phase invalidates cache");
    check(calls(pp,false,43,matrix,8,744,992)==plan.passes.length,"output dimensions invalidate cache");
    pp.release();
    check(GLES20.textures.isEmpty()&&GLES20.framebuffers.isEmpty()&&GLES20.programs.isEmpty(),"release retained resources");
  }
  static void slotResize() {
    GLES20.reset();
    PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy("sharp+dot+linear",4),true);
    draw(pp,true,42,MATRIX,7,720,960);
    int allocations=GLES20.allocationCalls;
    int first=GLES20.draws.get(0).framebuffer;
    draw(pp,false,42,MATRIX,7,744,992);
    check(GLES20.allocationCalls==allocations+1,"only physical mask slot resized");
    check(GLES20.framebuffers.contains(first),"unchanged source slot retained");
    check(GLES20.draws.get(3).framebuffer==first,"source pass still uses original framebuffer");
    int after=GLES20.allocationCalls;
    check(calls(pp,false,42,MATRIX,7,744,992)==1,"resized frame becomes retained");
    check(GLES20.allocationCalls==after,"stable resized frame allocates nothing");
    GLES20.failDrawNumber=GLES20.draws.size()+1;
    draw(pp,true,42,MATRIX,7,744,992);
    check(pp.getAppliedFilterChain().equals("nearest"),"draw failure fallback");
    check(calls(pp,false,42,MATRIX,7,744,992)==3,"failure invalidates partial retained result");
    pp.release();
  }
  static void peakResize() {
    GLES20.reset();
    PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy("sharp+dot+linear",1),true);
    pp.drawExternal(42,200,200,MATRIX,0,0,1000,1000,true);
    long initial=GLES20.liveTargetBytes;
    pp.drawExternal(42,1000,1000,MATRIX,0,0,200,200,true);
    check(GLES20.liveTargetBytes==initial,"swapped slot sizes retain same total storage");
    check(GLES20.peakTargetBytes==initial,"changed slots released before replacement allocation");
    pp.release();check(GLES20.liveTargetBytes==0,"release all target storage");
  }
  public static void main(String[] args) {
    for(int scale=1;scale<=4;scale++) {
      for(String key:PresentationChainTest.KEYS) retained(key,scale);
      for(String key:new String[]{"sharp+dot+linear","hq2x+dot+crt","crt+xbr2x+hq2x"}) retained(key,scale);
    }
    slotResize();peakResize();
    GLES20.reset();
    PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy("hq2x+dot+crt",4),true);
    int full=calls(pp,true,42,MATRIX,7,720,960), allocations=GLES20.allocationCalls;
    long bytes=GLES20.allocatedBytes;
    int queries=GLES20.attribQueries+GLES20.uniformQueries;
    int start=GLES20.draws.size();for(int i=0;i<100;i++)draw(pp,false,42,MATRIX,7,720,960);
    System.out.println("PresentationPerformanceTest: "+checks+" checks; 240x320 -> 720x960 hq2x+dot+crt: fresh="+full+" passes, 100 retained="+(GLES20.draws.size()-start)+" passes (previously "+(100*full)+"); retained allocations="+(GLES20.allocationCalls-allocations)+", location queries="+(GLES20.attribQueries+GLES20.uniformQueries-queries)+", initial texture bytes including HQX LUT="+bytes+", added cache texture bytes=0; no GPU FPS measured");
    pp.release();
  }
}
