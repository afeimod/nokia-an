/* Copyright 2026. Licensed under the Apache License, Version 2.0.
 *
 * Shared GLES 2.0 shader source and HQX lookup tables for JLmod and SIS.
 * HQX shader/table attribution and upstream notices are retained below.
 */
package javax.microedition.lcdui.graphics;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Pure-Java source generator for the shared GLES2 presentation filters. */
public final class PresentationShaders {
	private PresentationShaders() { }

	private static final String PRECISION = "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n";

	/** Vertex stage shared by both Android Canvas and SIS. */
	public static String vertex() {
		return PRECISION + "attribute vec2 a_position; attribute vec2 a_texcoord0;\n"
				+ "varying vec2 uv; void main(){gl_Position=vec4(a_position,0.,1.);uv=a_texcoord0;}\n";
	}

	/**
	 * Build a GLES2 fragment stage. Required uniforms are image, size, extent;
	 * matrix is used only when applyTransform is true. HQX additionally uses hqLut.
	 * CRT/scanlines/dot use gl_FragCoord multiplied by displayPixelScale so periods
	 * remain a few physical display pixels even when the host scales this view.
	 */
	public static String fragment(String filter, boolean externalOes, boolean applyTransform) {
		return fragment(filter, externalOes, applyTransform, false);
	}

	static String fragment(String filter, boolean externalOes, boolean applyTransform, boolean adaptiveBitmap) {
		if (filter == null) throw new IllegalArgumentException("filter == null");
		int scale = filterScale(filter);
		String head = (externalOes ? "#extension GL_OES_EGL_image_external : require\n" : "") + PRECISION
				+ "varying vec2 uv; uniform vec2 size; uniform vec2 extent;\n"
				+ "uniform vec2 displayPixelScale; uniform vec2 displayPixelOrigin;\n"
				+ (externalOes ? "uniform samplerExternalOES image;\n" : "uniform sampler2D image;\n")
				+ (applyTransform ? "uniform mat4 matrix;\n" : "")
				+ "vec2 mapUv(vec2 p){" + (applyTransform ? "return (matrix*vec4(p,0.,1.)).xy;" : "return p;") + "}\n"
				+ "vec2 safeUv(vec2 p){return clamp(p,vec2(.5)/size,max(vec2(.5)/size,extent-vec2(.5)/size));}\n"
				+ "vec4 samplePixel(vec2 p){"
				// An OES compositor can store several pixels per logical HQX texel. Read
				// its center consistently while retaining fractional uv for the subpixel rule.
				+ (externalOes && filter.startsWith("hq") ? "p=(floor(p*size)+.5)/size;" : "")
				+ "return texture2D(image,mapUv(safeUv(p)));}\n";
		if (filter.startsWith("hq")) return head + hqx(scale, adaptiveBitmap);
		if (filter.startsWith("xbr")) return head + xbr(scale);
		return head + standard(filter);
	}

	/** Return 1 for non-upscaling filters or the exact HQX/xBR output factor. */
	public static int filterScale(String filter) {
		if ("hq2x".equals(filter) || "xbr2x".equals(filter)) return 2;
		if ("hq3x".equals(filter) || "xbr3x".equals(filter)) return 3;
		if ("hq4x".equals(filter) || "xbr4x".equals(filter)) return 4;
		if ("nearest".equals(filter) || "linear".equals(filter) || "sharp".equals(filter)
				|| "crt".equals(filter) || "scanlines".equals(filter) || "dot".equals(filter)) return 1;
		throw new IllegalArgumentException("Unknown presentation filter: " + filter);
	}

	// Each physical pixel covers a box of producer texels. Combine adjacent weights into
	// one bilinear fetch per pair. Up to 4:1 reduction is exact even at fractional edges.
	// Larger footprints use three evenly spaced pairs per axis to bound fragment work.
	private static final String RESOLVE = """
            uniform vec2 resolveSpan;
            void axisWeights(float center, float span, out vec3 pos, out vec3 weight) {
                if (span <= 1.) {
                    pos = vec3(span == 0. ? floor(center) + .5 : center);
                    weight = vec3(1., 0., 0.);
                    return;
                }
                if (span > 4.) {
                    pos = center + vec3(-1., 0., 1.) * (span / 3.);
                    weight = vec3(1. / 3.);
                    return;
                }
                float lo = center - span * .5;
                float base = floor(lo);
                float offset = lo - base;
                vec4 w = clamp(vec4(offset + span) - vec4(0.,1.,2.,3.), 0., 1.);
                w.x -= offset;
                vec2 sums = w.xz + w.yw;
                pos = base + vec3(vec2(.5, 2.5) + w.yw / max(sums, vec2(.0001)), 4.5);
                weight = vec3(sums, max(0., offset + span - 4.)) / span;
            }
            vec3 resolvedRow(vec3 x, float y, vec3 weights) {
                vec3 row = samplePixel(vec2(x.x, y)).rgb * weights.x
                         + samplePixel(vec2(x.y, y)).rgb * weights.y;
                if (resolveSpan.x > 3.) row += samplePixel(vec2(x.z, y)).rgb * weights.z;
                return row;
            }
            vec3 resolvedPixel(vec2 p) {
                if (max(resolveSpan.x, resolveSpan.y) <= 1.) return samplePixel(p).rgb;
                vec3 x, y, wx, wy;
                axisWeights(p.x * size.x, resolveSpan.x, x, wx);
                axisWeights(p.y * size.y, resolveSpan.y, y, wy);
                x /= size.x;
                y /= size.y;
                vec3 col = resolvedRow(x, y.x, wx) * wy.x + resolvedRow(x, y.y, wx) * wy.y;
                if (resolveSpan.y > 3.) col += resolvedRow(x, y.z, wx) * wy.z;
                return col;
            }
            """;

	private static String standard(String filter) {
		String mode;
		if ("nearest".equals(filter)) mode = "";
		else if ("linear".equals(filter)) mode = "";
		else if ("sharp".equals(filter)) mode = ""
				+ "vec2 delta=max(resolveSpan,vec2(1.))/size;vec3 a=samplePixel(uv-vec2(delta.x,0.)).rgb,b=samplePixel(uv+vec2(delta.x,0.)).rgb;"
				+ "vec3 c=samplePixel(uv-vec2(0.,delta.y)).rgb,d=samplePixel(uv+vec2(0.,delta.y)).rgb;"
				+ "col=clamp(col+.5*(col-(a+b+c+d)*.25),vec3(0.),vec3(1.));";
		else if ("crt".equals(filter)) mode = "vec2 pixel=(gl_FragCoord.xy+displayPixelOrigin)*displayPixelScale;"
				+ "float stripe=mod(floor(pixel.x),3.);vec3 mask=vec3(.70);"
				+ "if(stripe<1.)mask.r=1.;else if(stripe<2.)mask.g=1.;else mask.b=1.;"
				+ "float line=.70+.30*(.5+.5*cos(6.2831853*pixel.y/3.));col*=mask*line;"
				+ "vec2 c=uv/max(extent,vec2(.0001))-.5;col*=1.-.04*dot(c*c,vec2(1.));";
		else if ("scanlines".equals(filter)) mode = "float py=mod(floor((gl_FragCoord.y+displayPixelOrigin.y)*displayPixelScale.y),3.);"
				+ "col*=mix(.68,1.,step(1.,py));";
		else if ("dot".equals(filter)) mode = "vec2 pixel=(gl_FragCoord.xy+displayPixelOrigin)*displayPixelScale;"
				+ "vec2 q=mod(floor(pixel),3.)-vec2(1.);"
				+ "float d=1.-smoothstep(.15,1.35,length(q));col*=mix(.68,1.,d);";
		else throw new IllegalArgumentException("Unknown presentation filter: " + filter);
		return RESOLVE + "void main(){vec3 col=resolvedPixel(uv);" + mode + "gl_FragColor=vec4(col,1.);}\n";
	}

	/*
	 * HQx shader is the two official libretro passes fused into one stage: it computes
	 * the exact 8-neighbor YUV pattern key from hqx-pass1.glsl, then uses the official
	 * 256 x (16*scale*scale) LUT and four original color samples from hqx-pass2.glsl.
	 * Sources: libretro/glsl-shaders hqx/shader-files/hqx-pass{1,2}.glsl.
	 * Copyright (C) 2003 Maxim Stepin, (C) 2010 Cameron Zemek, (C) 2014 Jules Blok.
	 * LGPL-2.1-or-later; full upstream license notice is included in the shader preamble.
	 */
	// EKA can mix repeated DSA pixels with native-resolution content in the same frame.
	// Test each block locally on the GPU. Keep the original fragment if it or any
	// corner differs from the center, including thin subpixel lines inside 4x blocks.
	private static final String PRESERVE_DETAIL = """
			vec2 center = (floor(uv * size) + .5) / size;
			vec2 radius = (.5 - .5 / HQS) / size;
			vec3 refColor = texture2D(image, mapUv(center)).rgb;
			vec3 original = texture2D(image, mapUv(uv)).rgb;
			if (any(notEqual(original, refColor)) ||
			    any(notEqual(texture2D(image, mapUv(center - radius)).rgb, refColor)) ||
			    any(notEqual(texture2D(image, mapUv(center + radius)).rgb, refColor)) ||
			    any(notEqual(texture2D(image, mapUv(center + vec2(radius.x, -radius.y))).rgb, refColor)) ||
			    any(notEqual(texture2D(image, mapUv(center + vec2(-radius.x, radius.y))).rgb, refColor))) {
			    gl_FragColor = vec4(original, 1.);
			    return;
			}
			""";

	private static String hqx(int scale, boolean adaptiveBitmap) {
		return "/* HQX LGPL-2.1-or-later; Copyright 2003 Maxim Stepin, 2010 Cameron Zemek, 2014 Jules Blok. */\n"
				+ "uniform sampler2D hqLut;\n"
				+ "const float HQS=" + scale + ".0;\n"
				+ "const mat3 yuv=mat3(.299,-.169,.5,.587,-.331,-.419,.114,.5,-.081);"
				+ "const vec3 yo=vec3(0.,.5,.5), yt=vec3(.188235294,.02745098,.023529412);"
				+ "float bitv(bool b){return b?1.:0.;}"
				+ "bool dif(vec3 a,vec3 b){return any(greaterThan(abs(a-b),yt));}"
				+ "void main(){vec2 fp=fract(uv*size),dx=vec2(1.,0.)/size,dy=vec2(0.,1.)/size;"
				+ (adaptiveBitmap ? PRESERVE_DETAIL : "")
				+ "vec3 w1=yuv*samplePixel(uv-dx-dy).rgb,w2=yuv*samplePixel(uv-dy).rgb,w3=yuv*samplePixel(uv+dx-dy).rgb;"
				+ "vec3 w4=yuv*samplePixel(uv-dx).rgb,w5=yuv*samplePixel(uv).rgb,w6=yuv*samplePixel(uv+dx).rgb;"
				+ "vec3 w7=yuv*samplePixel(uv-dx+dy).rgb,w8=yuv*samplePixel(uv+dy).rgb,w9=yuv*samplePixel(uv+dx+dy).rgb;"
				+ "float pat=bitv(dif(w5,w1))+2.*bitv(dif(w5,w2))+4.*bitv(dif(w5,w3))+8.*bitv(dif(w5,w4))+16.*bitv(dif(w5,w6))+32.*bitv(dif(w5,w7))+64.*bitv(dif(w5,w8))+128.*bitv(dif(w5,w9));"
				+ "float cr=bitv(dif(w4,w2))+2.*bitv(dif(w2,w6))+4.*bitv(dif(w8,w4))+8.*bitv(dif(w6,w8));"
				+ "float sub=dot(floor(fp*HQS),vec2(1.,HQS));vec2 lutUv=(vec2(pat,cr*HQS*HQS+sub)+.5)/vec2(256.,16.*HQS*HQS);"
				+ "vec4 wt=texture2D(hqLut,lutUv);float sum=max(dot(wt,vec4(1.)),.0001);wt/=sum;"
				+ "vec2 quad=sign(fp-.5);vec3 p1=samplePixel(uv).rgb;"
				+ "vec3 p2=samplePixel(uv+vec2(dx.x*quad.x,dy.y*quad.y)).rgb;"
				+ "vec3 p3=samplePixel(uv+vec2(dx.x*quad.x,0.)).rgb;vec3 p4=samplePixel(uv+vec2(0.,dy.y*quad.y)).rgb;"
				+ "gl_FragColor=vec4(wt.x*p1+wt.y*p2+wt.z*p3+wt.w*p4,1.);}\n";
	}

	/* Hyllian xBR-lv2 source body, MIT licensed. */
	private static final String XBR_BODY = """
void main()
{
    vec4 edri, edr, edr_l, edr_u, px; // px = pixel, edr = edge detection rule
    vec4 irlv0, irlv1, irlv2l, irlv2u, block_3d;
    vec4 fx, fx_l, fx_u; // inequations of straight lines.

    vec2 fp  = fract(texCoord*TextureSize);

    vec3 A1 = tex2D(decal, t1.xw ).xyz;
    vec3 B1 = tex2D(decal, t1.yw ).xyz;
    vec3 C1 = tex2D(decal, t1.zw ).xyz;
    vec3 A  = tex2D(decal, t2.xw ).xyz;
    vec3 B  = tex2D(decal, t2.yw ).xyz;
    vec3 C  = tex2D(decal, t2.zw ).xyz;
    vec3 D  = tex2D(decal, t3.xw ).xyz;
    vec3 E  = tex2D(decal, t3.yw ).xyz;
    vec3 F  = tex2D(decal, t3.zw ).xyz;
    vec3 G  = tex2D(decal, t4.xw ).xyz;
    vec3 H  = tex2D(decal, t4.yw ).xyz;
    vec3 I  = tex2D(decal, t4.zw ).xyz;
    vec3 G5 = tex2D(decal, t5.xw ).xyz;
    vec3 H5 = tex2D(decal, t5.yw ).xyz;
    vec3 I5 = tex2D(decal, t5.zw ).xyz;
    vec3 A0 = tex2D(decal, t6.xy ).xyz;
    vec3 D0 = tex2D(decal, t6.xz ).xyz;
    vec3 G0 = tex2D(decal, t6.xw ).xyz;
    vec3 C4 = tex2D(decal, t7.xy ).xyz;
    vec3 F4 = tex2D(decal, t7.xz ).xyz;
    vec3 I4 = tex2D(decal, t7.xw ).xyz;

    vec4 b  = vec4(dot(B ,rgbw), dot(D ,rgbw), dot(H ,rgbw), dot(F ,rgbw));
    vec4 c  = vec4(dot(C ,rgbw), dot(A ,rgbw), dot(G ,rgbw), dot(I ,rgbw));
    vec4 d  = b.yzwx;
    vec4 e  = vec4(dot(E,rgbw));
    vec4 f  = b.wxyz;
    vec4 g  = c.zwxy;
    vec4 h  = b.zwxy;
    vec4 i  = c.wxyz;
    
	vec4 i4, i5, h5, f4;
	
	float y_weight = XBR_Y_WEIGHT;
	
	if (small_details < 0.5)
	{
		i4 = vec4(dot(I4,rgbw), dot(C1,rgbw), dot(A0,rgbw), dot(G5,rgbw));
		i5 = vec4(dot(I5,rgbw), dot(C4,rgbw), dot(A1,rgbw), dot(G0,rgbw));
		h5 = vec4(dot(H5,rgbw), dot(F4,rgbw), dot(B1,rgbw), dot(D0,rgbw));
	}
    f4 = h5.yzwx;

    // These inequations define the line below which interpolation occurs.
    fx   = (Ao*fp.y+Bo*fp.x); 
    fx_l = (Ax*fp.y+Bx*fp.x);
    fx_u = (Ay*fp.y+By*fp.x);

    irlv1 = irlv0 = diff(e,f) * diff(e,h);

#ifdef CORNER_B
    irlv1      = (irlv0 * ( neq(f,b) * neq(h,d) + eq(e,i) * neq(f,i4) * neq(h,i5) + eq(e,g) + eq(e,c) ) );
#endif
#ifdef CORNER_D
    vec4 c1 = i4.yzwx;
    vec4 g0 = i5.wxyz;
    irlv1     = (irlv0  *  ( neq(f,b) * neq(h,d) + eq(e,i) * neq(f,i4) * neq(h,i5) + eq(e,g) + eq(e,c) ) * (diff(f,f4) * diff(f,i) + diff(h,h5) * diff(h,i) + diff(h,g) + diff(f,c) + eq(b,c1) * eq(d,g0)));
#endif
#ifdef CORNER_C
    irlv1     = (irlv0  * ( neq(f,b) * neq(f,c) + neq(h,d) * neq(h,g) + eq(e,i) * (neq(f,f4) * neq(f,i4) + neq(h,h5) * neq(h,i5)) + eq(e,g) + eq(e,c)) );
#endif

    irlv2l = diff(e,g) * diff(d,g);
    irlv2u = diff(e,c) * diff(b,c);

    vec4 fx45i = clamp((fx   + delta   -Co - Ci)/(2.0*delta  ), 0.0, 1.0);
    vec4 fx45  = clamp((fx   + delta   -Co     )/(2.0*delta  ), 0.0, 1.0);
    vec4 fx30  = clamp((fx_l + delta_l -Cx     )/(2.0*delta_l), 0.0, 1.0);
    vec4 fx60  = clamp((fx_u + delta_u -Cy     )/(2.0*delta_u), 0.0, 1.0);

    vec4 wd1, wd2;
	if (small_details < 0.5)
	{
		wd1 = wd( e, c,  g, i, h5, f4, h, f);
		wd2 = wd( h, d, i5, f, i4,  b, e, i);
	}

    edri  = step(wd1, wd2) * irlv0;
    edr   = step(wd1 + vec4(0.1, 0.1, 0.1, 0.1), wd2) * step(vec4(0.5, 0.5, 0.5, 0.5), irlv1);
    edr_l = step( lv2_cf*df(f,g), df(h,c) ) * irlv2l * edr;
    edr_u = step( lv2_cf*df(h,c), df(f,g) ) * irlv2u * edr;

    fx45  = edr   * fx45;
    fx30  = edr_l * fx30;
    fx60  = edr_u * fx60;
    fx45i = edri  * fx45i;

    px = step(df(e,f), df(e,h));

#ifdef SMOOTH_TIPS
    vec4 maximos = max(max(fx30, fx60), max(fx45, fx45i));
#endif
#ifndef SMOOTH_TIPS
    vec4 maximos = max(max(fx30, fx60), fx45);
#endif

    vec3 res1 = E;
    res1 = mix(res1, mix(H, F, px.x), maximos.x);
    res1 = mix(res1, mix(B, D, px.z), maximos.z);
    
    vec3 res2 = E;
    res2 = mix(res2, mix(F, B, px.y), maximos.y);
    res2 = mix(res2, mix(D, H, px.w), maximos.w);
    
    vec3 res = mix(res1, res2, step(c_df(E, res1), c_df(E, res2)));

    gl_FragColor = vec4(res,1.0);
}
""";

	private static final String XBR_MIT = """
/*
   Hyllian's xBR-lv2 Shader
   Copyright (C) 2011-2016 Hyllian - sergiogdb@gmail.com
   Permission is hereby granted, free of charge, to any person obtaining a copy
   of this software and associated documentation files (the "Software"), to deal
   in the Software without restriction, including without limitation the rights
   to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
   copies of the Software, and to permit persons to whom the Software is
   furnished to do so, subject to the following conditions:
   The above copyright notice and this permission notice shall be included in
   all copies or substantial portions of the Software.
   THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
   IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
   FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
   AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
   LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
   OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
   THE SOFTWARE.
*/
""";

	private static String xbr(int scale) {
		String body = XBR_BODY.replace("tex2D(decal,", "samplePixel(")
				.replace("texCoord*TextureSize", "uv*size")
				.replace("FragColor.xyz = res;", "gl_FragColor = vec4(res,1.0);");
		String hdr = XBR_MIT + PRECISION
				+ "#define XBR_SCALE " + scale + ".0\n#define XBR_LV2_COEFFICIENT 2.0\n"
				+ "#define XBR_EQ_THRESHOLD 15.0\n#define XBR_Y_WEIGHT 48.0\n#define lv2_cf XBR_LV2_COEFFICIENT\n#define small_details 0.0\n"
				+ "#define CORNER_C\n#define SMOOTH_TIPS\n#define mul(a,b) (b*a)\n";
		String prelude = "const float coef=2.0; const vec3 rgbw=vec3(14.352,28.176,5.472);"
				+ "const vec4 eq_threshold=vec4(15.);"
				+ "const vec4 Ao=vec4(1.,-1.,-1.,1.), Bo=vec4(1.,1.,-1.,-1.), Co=vec4(1.5,.5,-.5,.5);"
				+ "const vec4 Ax=vec4(1.,-1.,-1.,1.), Bx=vec4(.5,2.,-.5,-2.), Cx=vec4(1.,1.,-.5,0.);"
				+ "const vec4 Ay=vec4(1.,-1.,-1.,1.), By=vec4(2.,.5,-2.,-.5), Cy=vec4(2.,0.,-1.,.5), Ci=vec4(.25);"
				+ "const vec3 Y=vec3(.2126,.7152,.0722);\n";
		String helpers = XBR_HELPERS;
		String main = body;
		int open = main.indexOf('{');
		String taps = "float dx=1./size.x,dy=1./size.y;"
				+ "vec4 t1=uv.xxxy+vec4(-dx,0.,dx,-2.*dy),t2=uv.xxxy+vec4(-dx,0.,dx,-dy),"
				+ "t3=uv.xxxy+vec4(-dx,0.,dx,0.),t4=uv.xxxy+vec4(-dx,0.,dx,dy),"
				+ "t5=uv.xxxy+vec4(-dx,0.,dx,2.*dy),t6=uv.xyyy+vec4(-2.*dx,-dy,0.,dy),t7=uv.xyyy+vec4(2.*dx,-dy,0.,dy);";
		main = main.substring(0, open + 1) + taps + main.substring(open + 1);
		return hdr + prelude + helpers + main;
	}

	private static final String XBR_HELPERS = """
vec4 df(vec4 A,vec4 B){return abs(A-B);} vec4 diff(vec4 A,vec4 B){return step(vec4(.0001),abs(A-B));}
vec4 eq(vec4 A,vec4 B){return step(df(A,B),vec4(XBR_EQ_THRESHOLD));}
vec4 neq(vec4 A,vec4 B){return vec4(1.)-eq(A,B);}
vec4 wd(vec4 a,vec4 b,vec4 c,vec4 d,vec4 e,vec4 f,vec4 g,vec4 h){return df(a,b)+df(a,c)+df(d,e)+df(d,f)+4.*df(g,h);}
float c_df(vec3 c1,vec3 c2){vec3 v=abs(c1-c2);return v.r+v.g+v.b;}
const vec4 delta=vec4(1./XBR_SCALE),delta_l=vec4(.5/XBR_SCALE,1./XBR_SCALE,.5/XBR_SCALE,1./XBR_SCALE),delta_u=vec4(1./XBR_SCALE,.5/XBR_SCALE,1./XBR_SCALE,.5/XBR_SCALE);
""";

	/** Width of all embedded HQX lookup textures. */
	public static int lookupWidth() { return 256; }
	/** HQX LUT dimensions: 256 x (16 * factor squared). */
	public static int lookupHeight(String filter) {
		if (filter == null || !filter.startsWith("hq")) throw new IllegalArgumentException("HQX LUT key required");
		int s=filterScale(filter); return 16*s*s;
	}

	/**
	 * Return RGBA8 HQX lookup pixels in a direct buffer ready for glTexImage2D.
	 * Bind with GL_NEAREST and GL_CLAMP_TO_EDGE; pixels are decoded from the original
	 * libretro/glsl-shaders PNG table resources (HQX shaders/table are LGPL-2.1-or-later).
	 */
	private static final byte[][] LUT_CACHE = new byte[5][];
	public static ByteBuffer lookupRgba(String filter) {
		int s=filterScale(filter);
		if (s < 2) throw new IllegalArgumentException("HQX LUT is only used by hq2x/hq3x/hq4x");
		String png = s==2 ? HQ2_PNG : s==3 ? HQ3_PNG : HQ4_PNG;
		byte[] rgba;
		synchronized (LUT_CACHE) {
			rgba = LUT_CACHE[s];
			if (rgba == null) LUT_CACHE[s] = rgba = decodeLutPng(png, 256, 16*s*s);
		}
		ByteBuffer out=ByteBuffer.allocateDirect(rgba.length).order(ByteOrder.nativeOrder());
		out.put(rgba).position(0); return out;
	}

	private static byte[] decodeLutPng(String base64, int expectedWidth, int expectedHeight) {
		byte[] png = base64Decode(base64);
		int p=8,w=0,h=0,ct=-1,depth=0; ByteArrayOutputStream compressed=new ByteArrayOutputStream();
		while (p+12<=png.length) {
			int n=readInt(png,p); String type=new String(png,p+4,4);
			if (n<0 || p+12L+n>png.length) throw new IllegalStateException("Corrupt HQX table PNG");
			if ("IHDR".equals(type)) { w=readInt(png,p+8);h=readInt(png,p+12);depth=png[p+16]&255;ct=png[p+17]&255; }
			else if ("IDAT".equals(type)) compressed.write(png,p+8,n);
			p+=12+n; if ("IEND".equals(type)) break;
		}
		if(w!=expectedWidth||h!=expectedHeight||depth!=8||ct!=6) throw new IllegalStateException("Unexpected HQX LUT layout");
		int row=w*4, rawLen=h*(row+1); byte[] raw=new byte[rawLen];
		Inflater inflater=new Inflater(); inflater.setInput(compressed.toByteArray());
		try { int n=inflater.inflate(raw); if(n!=rawLen||!inflater.finished()) throw new IllegalStateException("Truncated HQX table"); }
		catch(DataFormatException e){throw new IllegalStateException("Invalid HQX table data",e);} finally {inflater.end();}
		byte[] rgba=new byte[w*h*4]; int in=0;
		for(int y=0;y<h;y++) { int filter=raw[in++]&255, rowOff=y*row, prev=rowOff-row;
			for(int x=0;x<row;x++) { int v=raw[in++]&255,a=x>=4?rgba[rowOff+x-4]&255:0,b=y>0?rgba[prev+x]&255:0,c=y>0&&x>=4?rgba[prev+x-4]&255:0;
				switch(filter){case 0:break;case 1:v+=a;break;case 2:v+=b;break;case 3:v+=(a+b)/2;break;case 4:v+=paeth(a,b,c);break;default:throw new IllegalStateException("Unknown PNG filter");}
				rgba[rowOff+x]=(byte)v;
			}
		}
		return rgba;
	}
	private static int paeth(int a,int b,int c){int p=a+b-c,pa=Math.abs(p-a),pb=Math.abs(p-b),pc=Math.abs(p-c);return pa<=pb&&pa<=pc?a:pb<=pc?b:c;}
	private static int readInt(byte[] b,int p){return (b[p]&255)<<24|(b[p+1]&255)<<16|(b[p+2]&255)<<8|(b[p+3]&255);}
	private static byte[] base64Decode(String s){String chars="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";ByteArrayOutputStream o=new ByteArrayOutputStream();int val=0,bits=-8;for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c=='=')break;int d=chars.indexOf(c);if(d<0)continue;val=(val<<6)|d;bits+=6;if(bits>=0){o.write((val>>bits)&255);bits-=8;}}return o.toByteArray();}

	private static final String HQ2_PNG =
			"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" +
			"I8ayWxxCAAAAAElFTkSuQmCC";
	private static final String HQ3_PNG =
			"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" +
			"U3pTAAAAAElFTkSuQmCC";
	private static final String HQ4_PNG =
			"iVBORw0KGgoAAAANSUhEUgAAAQAAAAEACAYAAABccqhmAAAABmJLR0QA/wD/AP+gvaeTAAAACXBIWXMAAAsTAAALEwEAmpwYAAAA" +
			"B3RJTUUH3gYUFDQZcLWyDAAAIABJREFUeNrtXeHWqygMnIDt+7/u3grZH4AiooJgbb/Gc/Z8y7VhCKEUlJloBSIC0aABzRoAFmWt" +
			"GZqhLQgA0UNjUY7tiZ1tXB6Szwd7rcGWl/Y1+AAhYJXgAwRO8MFL+y18Ymcb8IkdNqO8/Sl+KKtC/EEDlmf8QQNH7d/yv9S+Nv5X" +
			"+V8a/xr8mvj3aH8Ov2b8t7Y/4KX2egApBZAFWAMgYFFmQAEgBpgAKF+20BogNYA5fN4CegAhLiu4yK3twQBoAFEZPoEACvUBYAY4" +
			"bv8evqtqic8ASvwnQMXtJ1cHw9kXtT/Fr7EnQIX+UlH5qP1b/pfa18b/Kv9L43+MT5N9rf+59jP0cNb/2vHfMn5jvNReIbpG4un/" +
			"Byb3P+y+v4rAisChTDCWYCyIAWJYBjG0cgZMcxlu8gLg7EEAYP3fcny2itiG8gDiJwhV+AASfDrrv8fnGH/02AH/H3wlOXysrz38" +
			"uf88PhNi/5HBL+h/6hd/Ukt8Uv/g68vh+9r7xb8En+3sP6mq/s/EP/Z/tl/EHwf9z6fxc/Gvx8dgfCP8UIExwcr9g4HN3leh8cr9" +
			"ZUME2HE5zu0Y31eKARMiT77+c/jT3KWMLcWPx9wV+OwGtvEoDkCxfRf+uv6l/7pj/6/j70bpjA9WIIr9T/EVQP38r8V391vwFYwN" +
			"/ofZxBqa4q+ALL4FmXC/Z/xz/Rvwp9kuuU8PqPlXiilMOVPZksHAoH/TrxD7sqtyCBVX2o8EtkwYQEX4/+GhAEDTywwMGuGm86Gw" +
			"/e7zKT6K7C3r6TdLEcOyhoKF9UvYU/i+XGJvWUORgWWa8ckNjTP+n7FvjX+L/73ibzDoyb4i/tvtJzrtf+X4bxm/Md7K3q8O/CqB" +
			"pjVJKM/rJF4E/LFcvVTbDwD+Yd4HHNk/MVpEa1a7aPexvc3il9ob+jftWZfl0van+HP7UYQPgP+BJ3xXPut/vX1r/Nv87xP/J0ZL" +
			"p+Kfb/+jwf/a8d82fme81H5YRpGnCST8ZXYz1NPvT0KZwojw//6PgQdAoQlzGexmI+BJ89rzH2c2wTv4RMyL9sw2XIofr31r8VP/" +
			"c/gAT/++KGfws9ee/2A8KSqzb8MOfs/+P4o/M9ELzAF/Uc7gV/t/EP8SfCKe9sCuHubG+DOifXt4JLQV/679n4n/cw8fefwhxCON" +
			"y1zm3fs2bCpAeIHwjOagFyhskQAQxmgGQoJ7Nb5K6rsCXwH4B8VhzgaA8U34ufpT/6/sf4NBaYxhS4t/GBThZUZgB59vww/3+8U/" +
			"RF1H8Wfk8P9Bc7jfM/65/h2TOSa9Pz8D2LgsWd67r/hae+W/SP98xz7d8jXqcIUS++32qd32jcxgDJowGrd/JjAG7QYboGi3+RiZ" +
			"t1tIDOXe3W7bw074c/Dn8nDg/5jxf2lPPxP/f9C8sj+MP0iFlQIxLKtFWR3g2+l9B82/8NGq4Tj+TIDl+U2g8mX3d4AuiD9HbxKX" +
			"fwfCrv/JHgGZwXStPaY9oMkOFCq0PztBhP3na5q9eSo7/47x7Wa9e3fnHorx4vaUtZ83/UH6HvCPxz9Xx1H/PUAIffX07Y3LR/FT" +
			"0+TjluP/om0aCuwfAF5RHB9gvKK/5fHP/6XnwS/A0RX2ZmevsKe5C7/1SvdyD8x71n8HLXtSO37ov1eyn43rDu3I4TX3f+MEzGjr" +
			"hFb8xc/xmfgn+CH+aTzSz4T7z0b/w+vmF5jjekuvoTUApvkX+G581foVXMz2/zC411V4GQWCBTYRRnAz/pj80sR1p308ZvpKdfoC" +
			"psvr3HL7ygmgFj/ct83xt0m9Lv7xlm2NPahw3zbHf47pa322KLPGS557qoMVgNb7M4oxF9uDlesod8BCYblpMiBbYr/zAbN3+xW1" +
			"76GZQ1kV+vcyRGqvb8z+Hu4Fe9Q//ous+Yz90fD7S/G3IJPal8Q/jnVaLv6hMkRaM4e/843j+Cs/zeT+UhR/C0PpODiyH/TRNtDi" +
			"IECHE2Sb/TRQ809LNNp+Qqwt+YVxr4ysncvkl1ol9rSDPRzs4WL8eOMTytZ/hwdYU75Enu310RbwD8U/V4c9fASkBoJ7meA+m5bL" +
			"Vyph/MR2w+EeXg0M8wqPEAH9YJhX+Mu+CwdYMwIqHQf+DWT6CHL6Oxy2nOnKLVT7Hu0Yv6mBisDxly8tx5wGN7P6FUJ07nx3CXfQ" +
			"fnfkNv2lmcuG3SHREcbmvvkqftc0zQZRfUdtPIr/0QeOe5/bBhg3/QAMfDT/GTtMhx3W5X8r/OlINm/ud5hUdJ/3Jw5j/XMC977f" +
			"l8Pf/6BU+HeGVv9gTLaa+e8Cd+ICnL20arM3pu0XvBW/dQdoom0mu//cF0+5e7wTYa3aJ09j7Jj7Hsd1hzbm8EzjQ5TwC5wur7PL" +
			"7ewznHvww/3j14jGxp9Jy7z+Bef83jv77A5n8ed/j+NvR0pWdHY93hf3dTDQmlmxDgeKp7LSFoqhlYa17PYMcZmZiJlIKcAakE3K" +
			"pAAY6JHd2WPly1Dg0QDvwg94KX5sD6NhGIsyFMMagmH/9lUB1hBIAaMBHJ8bGHx7AfdYXSn3jlfvtL8Gf8LbwE/7L/Y/xkvtm/vf" +
			"bXJYawZYs3GDcSpDM4OhoGFGBiuNRfkufNLgkcGOS8ektAVYwcAuyqQZYNbQzCMztMaiHMdfR/EPZa1t4N9bZiDi41t2vxan8EnD" +
			"5vDT/kvx0/7TNXxizx/e5CPv8fFtBz5zKz7jvB6AbeTT98DnSvwt/9/dfrH/XPtiPQC//8UWH7mAj08qOotcy0dvxmdPzzzPhz/E" +
			"39UDaMQ/8v9QD4Cv7v8DPn4eH/fhV+oBHPU/DvQALva/UA8A3fQAzvDxRQ/gWvx1/dfpAbTz8b9fDyDG//N6AIE/rAin+MiBPnvW" +
			"vhW/xd7pAZjwFuAcH78RP+D1wH93+8X+g+3r+MTn+ciI7M7Yt+K32a/1AFDJp2/FD3h98N/dfrH/WPsn8nzrwPcOS9mt+0s9AJr5" +
			"+AA/QEQLvvK89gxfqMcb8QHgievwc/WH8/d34L+z/yP+PYUl5gvMsf+fhB/u98JP3/Xn4n/1+M/V/yTstk/0AEQPoAu+6AGEqIse" +
			"QFf7Qz6/6AEc2q9PoXyfHsB98Rc9gINznO/hg28flRQ9gCP7LX8Oz6tJ/EUP4DAAogeQDhjRA6hpv+gBNPaf6AE04oseQI8voOgB" +
			"zM8W/BMv0QPoYn/A5xc9gN/QA7gz/qIHsNt/hxNkFz74jr3oAeDv6wHcFX/RAxA9ANEDaPmA6AGs9zuiBxAvjUQPoA1f9ADO4Ise" +
			"gO+/Uj628SlIHO99LqOAzw4D/WKCZSId8fFfhqbW1uKHHChciG+YYBJ8Y5xtCR9/ZKLQfmucL4bdfrBED4BDLryo/YaJUKEH8DIz" +
			"PrkJhgKlL6cHEOxjvNQeJ/t/ij+IS/j4BmQNiLWGjcvN8T+JTxps2B2YL+HjG/fAmQYNjstx/Pf0AEIKn4dmDvx867ITncInDWsY" +
			"U/xL9AAsE4X+UxqWmUi/Kz/82r4uP3qf/PDn+fhx+8nVUZXfHpn88qX2kR4BneXzo1HPoDX+Lf73iz9Rqo9wdvw4fD2c9b92/KOD" +
			"nkYYP0v7ZD+q/Jy85CODVZjw3QTncqMnKx1nP/GN52SE7kkEez6yCvcxH0kqwbfz/gk8+A6x0RZxFx/+cfASH2f9j/AnvCr89Ezw" +
			"AT7APr+7xw8HTm/yvzr+jf73iT8z2D00q/UfxL79c/wtjD3tf+X4X+HXx9+Pn2X8h1754VO+cbTpsOHfvRxXdg/Yi4+9hb91vxc+" +
			"Zrkts9gKvgn/3f7Xxv+v+Q+/D0/9L4m/nWUAbve/WA+gNT98al+bH71Hfviz+dWdHoBFaL9lDeVPeZ/O7x6eCRTYz/x9mvFr+fwR" +
			"/hn71vi3+N8r/gaDnuxr+fTZ9hOd9r9y/LeM3xhvZf+u/PBozI/eIz/8Gv+8HkAon83vbpOz+GV6AHyaz7/Er7dvjX+b/33i/8Q4" +
			"nYqq5dPn2v9o8L92/LeN3xnvMj2A9F3nu/nQR/hb9+/mY/8V/wX/O/GH3nzo9GTRmPz/sHU24g34uBh/RMwHN2/Hv9t/wS+Lv9MD" +
			"MB/h/9foAfTID59vn+gB/Er8cwQh0QP4Ej2AHvnhz0wQYf8pegDfH/9cHaIHIHoATZfoAYgeQC7+ogdQ/AssegAt16foAXzrBCB6" +
			"AF+iB9AjP/zGB0QP4EfinyUIiR4AfiY/fLZ5ogfwM/HP1SF6AIdrNNEDED2Ahg+IHsB6vyN6APHSSPQA2vA/Qw/g/DOce/FFD6A1" +
			"P3shH39kn5ss4uN3yU9fiB/wUvxSPQDD/u1rxKcfDRb52ff0AHLtr8Gf8Dbwj/QAAl5q39z/bpPDSsPGfPxQDnx8aJiRwUpjUb4b" +
			"3+XWPebjQzOPzNAai3Ic/z09AK1hmYGHxqJ8Fp80bA5/Tw+AM/2n35mfHPjO/OoRH/80n74HPnfCf3f7xf6T7ZP96AEffSpX85F5" +
			"lZ88ux++DB9t+CrgbOAX6AF8tf+C/zfxh3fxkUUP4Fr8X+TjfyL+t+kB6AGKVFBZsgrKnQ0IHCSALB5wL2GNdbPIAyBDDAN2Z7mZ" +
			"KNh7xSVWRFBQsGBo/xLXesai9hOZW4K8D9/Yc/gMt4EKJ7CdxJtZ4Cty9gQQwZV74gM8+Z/Dr/HfQLMi/pr+/yb8kvgPcGKIH+H/" +
			"u/KTI7I7Y39vfvW1HgAq+fSt+AGvD/672y/2H2svegCiByD4ogcgegCiByD4HfBFD6Cz/f354UUP4LfjL3oA2D/S9LfzwwOiB/DL" +
			"8Rc9gKMAiB5AOmBED6Cm/aIH0Nh/ogfQiC96AL88AYgewJfoAWxPAKIH4Nrzt/UA7oy/6AHs9t/hBPnV+eFFD+C34y96AKIHIHoA" +
			"LR8QPYD1fkf0AOKlkegBtOGLHsCVzwBED+AoP3zEZ7cGZJMyef79iwnW56cPfPyXz29/Bn/KD1+Ib5hgEnxj3GdL9ATS9of64vzw" +
			"e3oAHHLhRe03TIQKPYOXWbc/5MrO6QEE/2O81B4n+3+KP4hL+PgGZA2ItYaNy83xP4kPDWPYJdAr4eMb98CZBg2Oy3H89/QA4Nv/" +
			"0MyBn2+ZCCfxScMaxhT/Ej0Ay0Sh/5SGZSbSPfPDW6cvgLgc8rGv7evyo5fkh9/DR6MeQdp+VOa3Rya/fI39dn737fZf6X8u/lf6" +
			"XxL/Y3ya7Gv9z7WfoYez/teOf3TQ08iNH7W1H13ykYkVgdWUgZSYYCzBWBD7E1IghlaeZ0RzGWl+ckr3zmX4bN2+2pUHED/hH2WU" +
			"4kdrZY9PZ/33+Bzjjx474P+LM7Wm+AfPA1L8uf88PhNi/5HBL+h/6hd/Ukt8Uv/m1fAaP7P/bYt/Cf78XMby+uXMbv9n4h/7P9sv" +
			"4o+D/ufT+Ln41+Of1wNI88OzIfL7ERXvSeL7Sk1HoKc9ay8+dAl+POauwGc3sM1ik6fYvgt/Xf/Sf92x/9fxd6N0xgcrEMX+p/gK" +
			"MzG+3f9afHe/BV/B2OB/qgfAYbWSwbcgE+73jH+ufwN+qgcQ7s9cgIvzw6f2tfnRe+SHb8mvvmp/ZX77fH75Cvut/O43+V8b/1b/" +
			"e8TfYNCTfWv/gdiC6LT/leO/NX6b4+dd+eHRmB+9R374NX6NnkFbfnvbaL+Z3/0m/2vj3+p/j/g/MU6nolr7z4LxaPC/dvy3xm9r" +
			"/AyrV65LLbLprPgzvPrc4cM/AApNmMteuDXly/PGK98N/JQP/ZxtuBQ/XvvW4qf+5/ARET0W5Qz+5ivvLf/BeFJUZt+GHfye/X8U" +
			"f2Z3Dv05nVSIyhn8av8P4l+CT8TTHtjVk7yrr48/L44p0FzMxb9r/2fi/9zDRx6/ox4A4QXCM5qDXiCoqDxGMxAS3KvxVVLfFfiO" +
			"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";
}
