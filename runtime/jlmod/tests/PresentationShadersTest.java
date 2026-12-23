import java.nio.ByteBuffer;
import javax.microedition.lcdui.graphics.PresentationShaders;

/** Pure Java checks for HQX LUT dimensions, cache copies, and generated uniform contracts. */
public final class PresentationShadersTest {
  static int checks;
  static void check(boolean ok) { checks++; if (!ok) throw new AssertionError("check " + checks); }
  public static void main(String[] args) {
    String[] keys={"hq2x","hq3x","hq4x","xbr2x","xbr3x","xbr4x","nearest","linear","sharp","crt","scanlines","dot"};
    int[] factors={2,3,4,2,3,4,1,1,1,1,1,1};
    for(int i=0;i<keys.length;i++) {
      check(PresentationShaders.filterScale(keys[i])==factors[i]);
      String gl=PresentationShaders.fragment(keys[i],false,false);
      check(gl.contains("uniform vec2 size") && gl.contains("uniform vec2 extent"));
      check(gl.contains("displayPixelScale"));
      check(!gl.contains("__HQ") && !gl.contains("__XBR"));
    }
    String linear=PresentationShaders.fragment("linear",false,false);
    check(linear.contains("void main(){vec3 col=samplePixel(uv).rgb;"));
    check(!linear.contains("samplePixel(uv-dx)"));
    check(!linear.contains(".5*col+.125"));
    String scan=PresentationShaders.fragment("scanlines",false,false);
    check(scan.contains("mix(.68,1."));
    check(scan.contains("),3.)"));
    String dot=PresentationShaders.fragment("dot",false,false);
    check(dot.contains("mix(.68,1.,d)"));
    check(dot.contains("floor(pixel),3."));
    String crt=PresentationShaders.fragment("crt",false,false);
    check(crt.contains("mask=vec3(.70)"));
     check(crt.contains("float line=.70+.30*"));
    check(crt.contains("pixel.y/3."));
    for(int i=0;i<3;i++) {
      String key="hq"+(i+2)+"x";
      ByteBuffer b=PresentationShaders.lookupRgba(key);
      check(b.isDirect() && b.remaining()==256*PresentationShaders.lookupHeight(key)*4);
      check(PresentationShaders.lookupWidth()==256);
    }
    check(PresentationShaders.fragment("hq2x",true,true).contains("samplerExternalOES image"));
    check(PresentationShaders.fragment("hq2x",false,true).contains("uniform mat4 matrix"));
    System.out.println("PresentationShadersTest: " + checks + " checks passed");
  }
}
