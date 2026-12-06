package android.graphics;

/** Host-only raster fake: nearest bitmap sampling, physical clip, affine transforms. */
public class Canvas {
    Bitmap b;float sx=1,sy=1,tx,ty;Rect clip=new Rect();Matrix matrix=new Matrix();
    java.util.ArrayDeque<Matrix> matrices=new java.util.ArrayDeque<>();
    public static float lastTextScale;public static boolean preserveBitmapClip;
    public Canvas(Bitmap bitmap){b=bitmap;clip.set(0,0,b.w,b.h);}
    public int getWidth(){return b.w;}public int getHeight(){return b.h;}
    public void setBitmap(Bitmap value){b=value;if(b!=null&&!preserveBitmapClip)clip.set(0,0,b.w,b.h);}
    public void setMatrix(Matrix m){sx=sy=1;tx=ty=0;matrix=m==null?new Matrix():new Matrix(m);}
    public void scale(float x,float y){sx*=x;sy*=y;}
    public void translate(float x,float y){tx+=x*sx;ty+=y*sy;}
    public void clipRect(float l,float t,float r,float d){if(!clip.intersect(Math.round(l*sx+tx),Math.round(t*sy+ty),Math.round(r*sx+tx),Math.round(d*sy+ty)))clip.set(0,0,0,0);}
    public void clipRect(Rect r){clipRect(r.left,r.top,r.right,r.bottom);}
    public void getClipBounds(Rect r){if(clip.width()<=0||clip.height()<=0)r.set(0,0,0,0);else r.set(Math.round((clip.left-tx)/sx),Math.round((clip.top-ty)/sy),Math.round((clip.right-tx)/sx),Math.round((clip.bottom-ty)/sy));}
    public void drawRect(float l,float t,float r,float d,Paint p){int a=Math.max(clip.left,Math.round(l*sx+tx)),z=Math.min(clip.right,Math.round(r*sx+tx)),v=Math.max(clip.top,Math.round(t*sy+ty)),q=Math.min(clip.bottom,Math.round(d*sy+ty));for(int y=v;y<q;y++)for(int x=a;x<z;x++)b.setPixel(x,y,p.getColor());}
    public void drawBitmap(Bitmap src,Rect from,RectF dest,Paint p){
        RectF mapped=new RectF(dest.left,dest.top,dest.right,dest.bottom);matrix.mapRect(mapped);
        int l=Math.round(mapped.left*sx+tx),t=Math.round(mapped.top*sy+ty),r=Math.round(mapped.right*sx+tx),d=Math.round(mapped.bottom*sy+ty);
        for(int y=Math.max(t,clip.top);y<Math.min(d,clip.bottom);y++)for(int x=Math.max(l,clip.left);x<Math.min(r,clip.right);x++){
            double px=(x+.5-tx)/sx,py=(y+.5-ty)/sy;
            double localX=matrix.inverseX(px,py),localY=matrix.inverseY(px,py);
            int sourceX=from.left+(int)Math.floor((localX-dest.left)*from.width()/dest.width());
            int sourceY=from.top+(int)Math.floor((localY-dest.top)*from.height()/dest.height());
            sourceX=Math.max(from.left,Math.min(from.right-1,sourceX));sourceY=Math.max(from.top,Math.min(from.bottom-1,sourceY));
            b.setPixel(x,y,src.pixel(sourceX,sourceY));
        }
    }
    public void drawBitmap(Bitmap src,Rect from,Rect dest,Paint p){drawBitmap(src,from,new RectF(dest.left,dest.top,dest.right,dest.bottom),p);}
    public void drawBitmap(int[] p,int off,int stride,float x,float y,int w,int h,boolean alpha,Paint paint){Bitmap s=new Bitmap(w,h);for(int j=0;j<h;j++)System.arraycopy(p,off+j*stride,s.pixels,j*w,w);drawBitmap(s,new Rect(0,0,w,h),new RectF(x,y,x+w,y+h),paint);}
    public void drawText(String s,float x,float y,Paint p){lastTextScale=sx;}
    public void drawText(String s,int start,int end,float x,float y,Paint p){lastTextScale=sx;}
    public void drawText(char[] s,int off,int len,float x,float y,Paint p){lastTextScale=sx;}
    public void drawPath(Path path,Paint p){}public void drawLine(float a,float c,float d,float e,Paint p){}
    public void drawArc(RectF r,float a,float z,boolean c,Paint p){}public void drawRoundRect(RectF r,float x,float y,Paint p){}
    public void save(){matrices.push(new Matrix(matrix));}public void restore(){matrix=matrices.pop();}public void concat(Matrix m){matrix.concat(m);}
}
