import android.opengl.GLES20;
import com.nokia.ultra.LcdContentColor;
import java.nio.FloatBuffer;
import java.util.Arrays;
import javax.microedition.lcdui.graphics.LcdColorMatrix;
import javax.microedition.lcdui.graphics.PresentationPolicy;
import javax.microedition.lcdui.graphics.PresentationPostProcessor;

/** Matrix contract and final-output selection; actual shader pixels are checked separately. */
public final class LcdColorMatrixTest {
  private static int checks;
  private static final FloatBuffer QUAD = FloatBuffer.wrap(new float[]{
      -1,1,0,0, -1,-1,0,1, 1,1,1,0, 1,-1,1,1});
  private static void check(boolean condition) {
    checks++;
    if (!condition) throw new AssertionError("LCD check " + checks);
  }
  private static void draw(PresentationPostProcessor processor) {
    processor.draw(42, 16, 16, 16, 16, QUAD, 96, 96);
  }
  private static void matrix(GLES20.Draw draw, float[] expected) {
    for (int row=0;row<4;row++) {
      check(Arrays.equals(draw.lcd[row], Arrays.copyOfRange(expected,row*5,row*5+4)));
      check(Math.abs(draw.lcd[4][row]-expected[row*5+4]/255f)<0.000001f);
    }
  }
  private static void rejected(float[] value) {
    boolean rejected=false;
    try { LcdColorMatrix.fromAndroid(value); } catch (IllegalArgumentException expected) { rejected=true; }
    check(rejected);
  }
  public static void main(String[] args) {
    check(LcdColorMatrix.fromAndroid(null).isIdentity());
    check(LcdColorMatrix.fromAndroid(LcdColorMatrix.IDENTITY.toAndroid()).isIdentity());
    rejected(new float[19]);
    float[] invalid=LcdColorMatrix.IDENTITY.toAndroid(); invalid[0]=Float.NaN; rejected(invalid);
    invalid[0]=Float.POSITIVE_INFINITY; rejected(invalid);
    String[] styles={"original","grayscale","low-color","green","amber","nokia"};
    int[] samples={0xff000000,0xffffffff,0xffff0000,0xff00ff00,0xff0000ff,0xff123456,0x7f80c040};
    for(String style:styles) for(int strength:new int[]{0,25,50,100}) {
      float[] source=LcdContentColor.matrix(style,strength);
      LcdColorMatrix matrix=LcdColorMatrix.fromAndroid(source);
      for(int sample:samples) check(matrix.transformArgb(sample)==LcdContentColor.transformArgb(sample,source));
      float[] snapshot=matrix.toAndroid(); source[0]=99; snapshot[0]=88;
      check(matrix.toAndroid()[0]!=99 && matrix.toAndroid()[0]!=88);
    }
    float[] tint=LcdContentColor.matrix("amber",75);
    String[] filters={"nearest","linear","sharp","hq2x","xbr4x","nearest+scanlines+dot","hq2x+crt"};
    for(String filter:filters) for(int failure=0;failure<3;failure++) {
      GLES20.reset();
      PresentationPostProcessor pp=new PresentationPostProcessor(new PresentationPolicy(filter,1));
      pp.setColorMatrix(LcdColorMatrix.fromAndroid(tint));
      if(failure==1) GLES20.failAllocations=1;
      if(failure==2) GLES20.failDrawNumber=1;
      draw(pp);
      check(!GLES20.draws.isEmpty());
      for(GLES20.Draw call:GLES20.draws)
        matrix(call,call.framebuffer==0?tint:LcdColorMatrix.IDENTITY.toAndroid());
      int before=GLES20.draws.size();
      pp.setColorMatrix(null); draw(pp);
      for(GLES20.Draw call:GLES20.draws.subList(before,GLES20.draws.size()))
        matrix(call,LcdColorMatrix.IDENTITY.toAndroid());
      pp.release();
      check(GLES20.textures.isEmpty() && GLES20.framebuffers.isEmpty() && GLES20.programs.isEmpty());
    }
    GLES20.reset();
    PresentationPostProcessor sis=new PresentationPostProcessor(new PresentationPolicy("nearest+dot",1),true);
    sis.drawExternal(42,16,16,new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1},0,0,96,96);
    for(GLES20.Draw call:GLES20.draws) matrix(call,LcdColorMatrix.IDENTITY.toAndroid());
    sis.release();
    System.out.println("LcdColorMatrixTest: "+checks+" checks passed (including default SIS identity)");
  }
}
