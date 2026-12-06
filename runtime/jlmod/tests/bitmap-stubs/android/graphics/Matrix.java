package android.graphics;

/** Host-only affine geometry; exercises all MIDP orthogonal transforms. */
public class Matrix {
    double a=1,b,c,d=1,tx,ty;
    public Matrix() {}
    public Matrix(Matrix m) { a=m.a;b=m.b;c=m.c;d=m.d;tx=m.tx;ty=m.ty; }
    public void concat(Matrix m) {
        double na=a*m.a+c*m.b, nb=b*m.a+d*m.b, nc=a*m.c+c*m.d, nd=b*m.c+d*m.d;
        double nx=a*m.tx+c*m.ty+tx, ny=b*m.tx+d*m.ty+ty;
        a=na;b=nb;c=nc;d=nd;tx=nx;ty=ny;
    }
    public void preRotate(float degrees) { preRotate(degrees,0,0); }
    public void preRotate(float degrees,float px,float py) {
        double radians=Math.toRadians(degrees),cos=Math.rint(Math.cos(radians)),sin=Math.rint(Math.sin(radians));
        Matrix m=new Matrix();m.a=cos;m.b=sin;m.c=-sin;m.d=cos;m.tx=px-cos*px+sin*py;m.ty=py-sin*px-cos*py;concat(m);
    }
    public void preScale(float sx,float sy) { preScale(sx,sy,0,0); }
    public void preScale(float sx,float sy,float px,float py) {
        Matrix m=new Matrix();m.a=sx;m.d=sy;m.tx=px*(1-sx);m.ty=py*(1-sy);concat(m);
    }
    public void postTranslate(float x,float y) {tx+=x;ty+=y;}
    public double x(double x,double y) {return a*x+c*y+tx;}
    public double y(double x,double y) {return b*x+d*y+ty;}
    public double inverseX(double x,double y) {return (d*(x-tx)-c*(y-ty))/(a*d-b*c);}
    public double inverseY(double x,double y) {return (-b*(x-tx)+a*(y-ty))/(a*d-b*c);}
    public void mapRect(RectF r) {
        double x0=x(r.left,r.top),x1=x(r.right,r.top),x2=x(r.left,r.bottom),x3=x(r.right,r.bottom);
        double y0=y(r.left,r.top),y1=y(r.right,r.top),y2=y(r.left,r.bottom),y3=y(r.right,r.bottom);
        r.set((float)Math.min(Math.min(x0,x1),Math.min(x2,x3)),(float)Math.min(Math.min(y0,y1),Math.min(y2,y3)),
              (float)Math.max(Math.max(x0,x1),Math.max(x2,x3)),(float)Math.max(Math.max(y0,y1),Math.max(y2,y3)));
    }
}
