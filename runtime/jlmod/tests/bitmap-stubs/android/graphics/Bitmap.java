package android.graphics;

/** Host-only ARGB storage and generation IDs, including crop/orthogonal transformation. */
public class Bitmap {
    private static int nextGeneration;private int generation=++nextGeneration;
    public static int maxAllocationPixels=Integer.MAX_VALUE;
    public static int allocationAttempts;
    public enum Config {ARGB_8888}
    final int w,h;final int[] pixels;
    Bitmap(int width,int height){allocationAttempts++;if((long)width*height>maxAllocationPixels)throw new OutOfMemoryError("fake allocation cap");w=width;h=height;pixels=new int[w*h];}
    public int getWidth(){return w;}public int getHeight(){return h;}
    public int pixel(int x,int y){return pixels[y*w+x];}
    public int getGenerationId(){return generation;}
    public void setPixel(int x,int y,int color){pixels[y*w+x]=color;generation=++nextGeneration;}
    public static Bitmap createBitmap(int w,int h,Config c){return new Bitmap(w,h);}
    public static Bitmap createBitmap(int[] pixels,int w,int h,Config c){Bitmap result=new Bitmap(w,h);System.arraycopy(pixels,0,result.pixels,0,w*h);return result;}
    public static Bitmap createBitmap(Bitmap src,int x,int y,int w,int h){return createBitmap(src,x,y,w,h,null,false);}
    public static Bitmap createBitmap(Bitmap src,int x,int y,int w,int h,Matrix matrix,boolean filter){
        RectF dest=new RectF(0,0,w,h);if(matrix!=null)matrix.mapRect(dest);
        Bitmap result=new Bitmap(Math.round(dest.width()),Math.round(dest.height()));
        for(int j=0;j<result.h;j++)for(int i=0;i<result.w;i++){
            double px=dest.left+i+.5,py=dest.top+j+.5;
            int ix=matrix==null?i:(int)Math.floor(matrix.inverseX(px,py));
            int iy=matrix==null?j:(int)Math.floor(matrix.inverseY(px,py));
            result.pixels[j*result.w+i]=src.pixel(x+ix,y+iy);
        }
        return result;
    }
    public static Bitmap createScaledBitmap(Bitmap src,int w,int h,boolean filter){Bitmap result=new Bitmap(w,h);for(int j=0;j<h;j++)for(int i=0;i<w;i++)result.pixels[j*w+i]=src.pixel(i*src.w/w,j*src.h/h);return result;}
    public Bitmap copy(Config config,boolean mutable){return createBitmap(pixels,w,h,config);}
    public void eraseColor(int color){java.util.Arrays.fill(pixels,color);generation=++nextGeneration;}
    public void recycle(){}public void prepareToDraw(){}
    public void getPixels(int[] target,int off,int stride,int x,int y,int width,int height){for(int j=0;j<height;j++)System.arraycopy(pixels,(y+j)*w+x,target,off+j*stride,width);}
}
