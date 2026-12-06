import android.opengl.GLES20;
import java.nio.FloatBuffer;
import javax.microedition.lcdui.graphics.PresentationPolicy;
import javax.microedition.lcdui.graphics.PresentationPostProcessor;

/** GLES state/lifetime tests. Shader compilation/pixel validation is done separately with Mesa. */
public final class PresentationPostProcessorTest {
	private static int checks;
	private static void check(boolean condition) {
		checks++;
		if (!condition) throw new AssertionError("check " + checks);
	}
	private static final FloatBuffer QUAD = FloatBuffer.wrap(new float[]{
		-.75f,.75f,0,0, -.75f,-.75f,0,1, .75f,.75f,1,0, .75f,-.75f,1,1});
	private static void draw(PresentationPostProcessor processor) {
		processor.draw(42, 256, 512, 240, 320, QUAD, 1080, 1920);
	}
	private static void released(PresentationPostProcessor processor) {
		processor.release(); processor.release();
		check(GLES20.textures.isEmpty()); check(GLES20.framebuffers.isEmpty());
		check(GLES20.programs.isEmpty()); check(GLES20.shaders.isEmpty());
	}
	public static void main(String[] args) {
		GLES20.reset();
		PresentationPostProcessor consumedCursor = new PresentationPostProcessor(new PresentationPolicy("nearest",1));
		QUAD.position(16); // Canvas.updateSize historically leaves its producer cursor consumed.
		draw(consumedCursor);
		check(GLES20.draws.size()==1 && GLES20.draws.get(0).texture==42);
		QUAD.position(0);
		released(consumedCursor);

		String[] direct = {"nearest","linear","sharp","crt","scanlines","dot"};
		for (String filter : direct) for (int renderScale=1; renderScale<=4; renderScale++) {
			GLES20.reset();
			PresentationPostProcessor pp = new PresentationPostProcessor(new PresentationPolicy(filter,renderScale));
			pp.setDisplayPixelScale(2f,2.5f); draw(pp);
			check(GLES20.draws.size()==1 && GLES20.draws.get(0).texture==42);
			check(GLES20.draws.get(0).framebuffer==0);
			check(GLES20.draws.get(0).width==1080 && GLES20.draws.get(0).height==1920);
			check(GLES20.allocationCalls==0); // renderScale never implies filter upscaling
			int expectedFilter="linear".equals(filter)?GLES20.GL_LINEAR:GLES20.GL_NEAREST;
			check(GLES20.textureParameters.get("42:"+GLES20.GL_TEXTURE_MIN_FILTER)==expectedFilter);
			check(GLES20.textureParameters.get("42:"+GLES20.GL_TEXTURE_MAG_FILTER)==expectedFilter);
			check(GLES20.draws.get(0).quad[0]==-.75f && GLES20.draws.get(0).quad[3]==0f);
			released(pp);
		}
		String[] scaled={"hq2x","hq3x","hq4x","xbr2x","xbr3x","xbr4x"};
		for(String filter:scaled) {
			GLES20.reset();
			PresentationPolicy policy=new PresentationPolicy(filter,1);
			PresentationPostProcessor pp=new PresentationPostProcessor(policy);
			draw(pp);int factor=policy.filterScale;
			check(policy.needsScaling && policy.upscale==1);
			check(GLES20.draws.size()==2);
			GLES20.Draw first=GLES20.draws.get(0),last=GLES20.draws.get(1);
			check(first.framebuffer!=0 && first.texture==42);
			check(first.width==240*factor && first.height==320*factor);
			check(first.quad[1]==-1f && first.quad[3]==0f && first.quad[7]==320f/512f);
			check(last.framebuffer==0 && last.width==1080 && last.height==1920);
			check(last.texture!=42); // filter output is copied, never sampled while attached
			check(GLES20.activeTexture==GLES20.GL_TEXTURE0 && GLES20.boundTextures.get(GLES20.GL_TEXTURE0)==42);
			int allocations=GLES20.allocationCalls;draw(pp);check(GLES20.allocationCalls==allocations);
			released(pp);
		}
		GLES20.reset();GLES20.failAllocations=1;
		PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy("xbr4x",1));
		draw(pp);check(GLES20.draws.size()==1 && GLES20.draws.get(0).texture==42);
		check(GLES20.allocationCalls==1);int attempts=GLES20.allocationCalls;
		draw(pp);check(GLES20.allocationCalls==attempts);released(pp);

		GLES20.reset();GLES20.maxTextureSize=512;
		pp=new PresentationPostProcessor(new PresentationPolicy("hq4x",1));
		draw(pp);check(GLES20.draws.size()==1 && GLES20.draws.get(0).framebuffer==0);
		check(GLES20.allocationCalls==1); // lookup only; exact 4x target does not fit
		released(pp);

		GLES20.reset();GLES20.failShaderContaining="irlv0";
		pp=new PresentationPostProcessor(new PresentationPolicy("xbr2x",4));
		draw(pp);check(GLES20.draws.size()==1 && GLES20.draws.get(0).texture==42);
		released(pp);
		System.out.println("PresentationPostProcessorTest: " + checks + " checks passed (GL state fake)");
	}
}
