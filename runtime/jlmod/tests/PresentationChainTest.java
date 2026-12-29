import android.opengl.GLES20;
import java.nio.FloatBuffer;
import javax.microedition.lcdui.graphics.*;

/** Actual production GL orchestration on deterministic state fake, not pixel execution. */
public final class PresentationChainTest {
  static int checks;
  static final String[] KEYS = {"nearest","linear","sharp","hq2x","hq3x","hq4x","xbr2x","xbr3x","xbr4x","scanlines","dot","crt"};
  static final FloatBuffer QUAD = FloatBuffer.wrap(new float[]{-1,1,0,0,-1,-1,0,1,1,1,1,0,1,-1,1,1});
  static final float[] MATRIX = {1,0,0,0,0,-1,0,0,0,0,1,0,0,1,0,1};
  static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }
  static void draw(PresentationPostProcessor pp, boolean external) {
    if(external) pp.drawExternal(42,8,12,MATRIX,7,9,64,96);
    else pp.draw(42,16,16,8,12,QUAD,64,96);
  }
  static void release(PresentationPostProcessor pp) {
    pp.release();pp.release();
    check(GLES20.textures.isEmpty()&&GLES20.framebuffers.isEmpty()&&GLES20.programs.isEmpty()&&GLES20.shaders.isEmpty(),"release all resources");
  }
  static void chain(String key,boolean external) {
    GLES20.reset();
    PresentationPolicy policy=new PresentationPolicy(key,4);
    PresentationRenderPlan plan=PresentationRenderPlan.create(policy,8,12,64,96,4096);
    PresentationPostProcessor pp=new PresentationPostProcessor(policy,external);
    draw(pp,external);
    check(pp.getAppliedFilterChain().equals(key),"applied all "+key);
    check(GLES20.draws.size()==plan.passes.length,"pass count "+key);
    int oes=0;
    for(int i=0;i<plan.passes.length;i++) {
      GLES20.Draw d=GLES20.draws.get(i);
      PresentationRenderPlan.Pass p=plan.passes[i];
      check(d.width==p.width&&d.height==p.height,"pass dimensions "+key+"/"+i);
      check((d.framebuffer==0)==p.output,"output attachment "+key);
      if(d.fragment.contains("samplerExternalOES")) {
        oes++;check(i==0&&external,"OES first only "+key);
        check(java.util.Arrays.equals(d.matrix,MATRIX),"first matrix exactly once");
      } else check(d.matrix==null,"no matrix on intermediate "+key);
      check(i==0?d.texture==42:d.texture!=42,"previous pass sampled "+key);
      if(PresentationPolicy.isScreenMask(p.filter)) {
        check(d.width==64&&d.height==96,"physical mask dimensions");
        check(d.pixelScale[0]==1&&d.pixelScale[1]==(!external&&!p.output?-1:1),"physical mask scale / final Y orientation");
        check(d.origin[0]==(p.output?0:external?7:0)&&d.origin[1]==(p.output?0:external?9:-96),"mask phase maps to final screen origin");
      }
      if(i==0&&!external) check(d.extent[0]==.5f&&d.extent[1]==.75f,"padded input UV clamp");
    }
    check(oes==(external?1:0),"OES pass count");
    check((long)plan.slotWidths[0]*plan.slotHeights[0]+(long)plan.slotWidths[1]*plan.slotHeights[1]<=PresentationPolicy.MAX_INTERMEDIATE_PIXELS,"combined budget");
    int allocations=GLES20.allocationCalls; int queries=GLES20.attribQueries+GLES20.uniformQueries;draw(pp,external);
    check(GLES20.allocationCalls==allocations,"stable dimensions reuse buffers");
    check(GLES20.attribQueries+GLES20.uniformQueries==queries,"no per-frame location queries");
    if(external) {
      int passes=GLES20.draws.size();
      pp.drawExternal(42,8,12,MATRIX,7,9,64,96,false);
      check(GLES20.draws.size()==passes+1,"retained chain redraws output only "+key);
      check(GLES20.draws.get(passes).framebuffer==0,"retained chain still presents output");
      check(GLES20.allocationCalls==allocations,"retained cache needs no added textures");
    }
    release(pp);
  }
  static void maskPhase() {
    FloatBuffer letterbox=FloatBuffer.wrap(new float[]{-.5f,.75f,0,0,-.5f,-.75f,0,1,.5f,.75f,1,0,.5f,-.75f,1,1});
    for(String mask:new String[]{"dot","crt","scanlines"}) {
      GLES20.reset();
      PresentationPostProcessor direct=new PresentationPostProcessor(new PresentationPolicy("nearest+"+mask,1));
      direct.draw(42,16,16,8,12,letterbox,128,192);
      GLES20.Draw finalMask=GLES20.draws.get(GLES20.draws.size()-1);
      check(finalMask.pixelScale[1]==1&&finalMask.origin[0]==0&&finalMask.origin[1]==0,"final mask coordinates unchanged");
      release(direct);
      GLES20.reset();
      PresentationPostProcessor intermediate=new PresentationPostProcessor(new PresentationPolicy(mask+"+nearest",1));
      intermediate.draw(42,16,16,8,12,letterbox,128,192);
      GLES20.Draw buffered=GLES20.draws.get(0),copy=GLES20.draws.get(1);
      check(buffered.width==64&&buffered.height==144,"mask uses fitted physical rectangle");
      check(buffered.origin[0]==32&&buffered.origin[1]==-168&&buffered.pixelScale[1]==-1,"letterbox offset and reflected phase");
      check(buffered.quad[1]==-1&&buffered.quad[3]==0&&copy.quad[1]==.75f&&copy.quad[3]==0,"FBO bottom-zero to final top-zero UV orientation unchanged");
      for(float localY:new float[]{.5f,37.5f,143.5f}) {
        float directY=(24+144-localY+finalMask.origin[1])*finalMask.pixelScale[1];
        float bufferedY=(localY+buffered.origin[1])*buffered.pixelScale[1];
        check(directY==bufferedY,"direct and intermediate physical mask pixel agree");
      }
      release(intermediate);
    }
  }
  static void adaptiveBitmap() {
    for(String failure:new String[]{"none","grid","texture","shader","allocation","draw"}) {
      GLES20.reset();
      if(failure.equals("texture"))GLES20.maxTextureSize=1024;
      if(failure.equals("shader"))GLES20.failShaderContaining="refColor";
      PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy("nearest",4),true,true);
      if(failure.equals("allocation"))GLES20.failAllocations=1;
      if(failure.equals("draw"))GLES20.failDrawNumber=1;
      int width=failure.equals("grid")?959:960;
      pp.drawExternal(42,width,1280,MATRIX,7,9,480,640);
      boolean success=failure.equals("none");
      check(pp.isAdaptiveBitmapApplied()==success,"report only executed bitmap reconstruction "+failure);
      check(pp.getAppliedFilterChain().equals("nearest")&&pp.getFallbackReason().isEmpty()==success,"independent filter and fallback "+failure);
      GLES20.Draw last=GLES20.draws.get(GLES20.draws.size()-1);
      check(last.framebuffer==0&&last.width==480&&last.height==640,"fitted LCD after "+failure);
      if(success) {
        check(last.resolveSpan[0]==2&&last.resolveSpan[1]==2,"area resolve after adaptive pass");
        check(GLES20.draws.size()==2&&java.util.Arrays.equals(GLES20.draws.get(0).matrix,MATRIX)&&last.matrix==null,"single OES transform");
        pp.drawExternal(42,width,1280,MATRIX,7,9,480,640,false);
        check(GLES20.draws.size()==3&&pp.isAdaptiveBitmapApplied(),"reuse retained adaptive result");
      }
      release(pp);
    }
  }
  public static void main(String[] args) {
    adaptiveBitmap();
    for(String filter:new String[]{"nearest","linear","sharp","crt","scanlines","dot"})
      for(int scale=1;scale<=4;scale++) {
        GLES20.reset();
        PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy(filter,scale));
        pp.setFinalLinearSampling(false);
        pp.draw(42,256,512,240,320,QUAD,1080,1920);
        check(GLES20.draws.size()==1,"single-pass raster output "+filter+"/"+scale);
        int expected=filter.equals("linear")?GLES20.GL_LINEAR:GLES20.GL_NEAREST;
        check(GLES20.textureParameters.get("42:"+GLES20.GL_TEXTURE_MIN_FILTER)==expected,
            "filter sampling mode "+filter+"/"+scale);
        release(pp);
      }
    for (boolean external : new boolean[]{false,true}) for (int scale=1;scale<=4;scale++) {
      GLES20.reset();
      PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy("nearest",scale),external);
      FloatBuffer fitted=FloatBuffer.wrap(new float[]{-.5f,1,0,0,-.5f,-1,0,1,.5f,1,1,0,.5f,-1,1,1});
      if(external) pp.drawExternal(42,240*scale,320*scale,MATRIX,120,0,240,320);
      else pp.draw(42,256*scale,512*scale,240*scale,320*scale,fitted,480,320);
      GLES20.Draw out=GLES20.draws.get(0);
      int span=scale==1?0:scale;
      check(out.resolveSpan[0]==span&&out.resolveSpan[1]==span,"resolve uses fitted viewport and active pixels");
      check(GLES20.textureParameters.get("42:"+GLES20.GL_TEXTURE_MIN_FILTER)==(scale==1?GLES20.GL_NEAREST:GLES20.GL_LINEAR),"paired area taps");
      if(external) pp.drawExternal(42,240*scale,320*scale,MATRIX,120,0,960,1280);
      else pp.draw(42,256*scale,512*scale,240*scale,320*scale,fitted,1920,1280);
      check(GLES20.draws.get(1).resolveSpan[0]==0,"larger viewport clears old reduction");
      release(pp);
    }
    maskPhase();
    check(PresentationPolicy.normalizeFilterChain(" HQ2X + Dot + CRT ").equals("hq2x+dot+crt"),"canonical normalization");
    for(String invalid:new String[]{"","dot+","+dot","dot++crt","dot+crt+linear+sharp","invalid"}) {
      check(!PresentationPolicy.isValidFilterChain(invalid),"reject invalid "+invalid);
      check(PresentationPolicy.normalizeFilter(invalid).equals("nearest"),"preference recovery");
    }
    check(!PresentationPolicy.isValidFilterChain(null),"null invalid");
    PresentationPolicy policy=new PresentationPolicy("sharp+hq2x+xbr4x",3);
    check(policy.filterScale==4&&policy.needsScaling&&policy.upscale==3,"max factor not product");
    String[] mutable=policy.filters();mutable[0]="dot";check(policy.filters()[0].equals("sharp"),"immutable stages");
    int chains=0;
    for(String a:KEYS)for(String b:KEYS)for(String c:KEYS)for(boolean external:new boolean[]{false,true}) {
      chain(a+"+"+b+"+"+c,external);chains++;
    }
    for(String a:KEYS)for(String b:KEYS)for(boolean external:new boolean[]{false,true}) {chain(a+"+"+b,external);chains++;}
    for(boolean external:new boolean[]{false,true}) {
      GLES20.reset();
      PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy("sharp+dot+linear",1),external);
      GLES20.failAllocations=1;draw(pp,external);
      check(pp.getAppliedFilterChain().equals("linear")&&!pp.getFallbackReason().isEmpty(),"allocation fallback visible");
      check(GLES20.draws.size()==1,"failed buffers do not draw stale partial chain");
      int allocations=GLES20.allocationCalls;draw(pp,external);check(GLES20.allocationCalls==allocations,"no failed allocation spin");release(pp);
      GLES20.reset();GLES20.failShaderContaining="irlv0";
      pp=new PresentationPostProcessor(new PresentationPolicy("xbr2x+dot",1),external);draw(pp,external);
      check(pp.getAppliedFilterChain().equals("nearest+dot")&&!pp.getFallbackReason().isEmpty(),"shader layer fallback visible");release(pp);
      GLES20.reset();pp=new PresentationPostProcessor(new PresentationPolicy("sharp+crt",1),external);
      GLES20.failDrawNumber=1;draw(pp,external);
      check(pp.getAppliedFilterChain().equals("nearest")&&!pp.getFallbackReason().isEmpty(),"draw error fallback visible");release(pp);
    }
    PresentationRenderPlan limited=PresentationRenderPlan.create(new PresentationPolicy("dot+linear+crt",1),240,320,4096,4096,4096);
    check(limited.passes.length==1&&limited.appliedFilterChain.equals("crt")&&!limited.fallbackReason.isEmpty(),"no lower-resolution mask budget fallback");
    for(boolean external:new boolean[]{false,true}) {
      GLES20.reset();GLES20.maxTextureSize=16;
      PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy("dot+linear+crt",1),external);draw(pp,external);
      check(pp.getAppliedFilterChain().equals("crt")&&!pp.getFallbackReason().isEmpty(),"limit fallback status");
      check(GLES20.allocationCalls==0&&GLES20.draws.size()==1,"limit fallback avoids allocations");release(pp);
    }
    System.out.println("PresentationChainTest: "+checks+" checks, "+chains+" ordered chains (2D + OES fake), resources/UV/matrix/physical/budget/fallback passed");
  }
}
