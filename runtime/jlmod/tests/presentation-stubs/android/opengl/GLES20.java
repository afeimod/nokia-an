package android.opengl;

import java.nio.Buffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Deterministic GLES state fake, isolated from production sources. No shader execution. */
public final class GLES20 {
	public static final int GL_VERTEX_SHADER=1, GL_FRAGMENT_SHADER=2, GL_COMPILE_STATUS=3,
		GL_LINK_STATUS=4, GL_MAX_TEXTURE_SIZE=5, GL_SCISSOR_TEST=6, GL_TEXTURE0=7,
		GL_TEXTURE_2D=8, GL_TRIANGLE_STRIP=9, GL_FLOAT=10, GL_FRAMEBUFFER=11,
		GL_RGBA=12, GL_UNSIGNED_BYTE=13, GL_COLOR_ATTACHMENT0=14, GL_FRAMEBUFFER_COMPLETE=15,
		GL_NO_ERROR=0, GL_TEXTURE_MIN_FILTER=16, GL_TEXTURE_MAG_FILTER=17, GL_NEAREST=18,
		GL_LINEAR=19, GL_TEXTURE_WRAP_S=20, GL_TEXTURE_WRAP_T=21, GL_CLAMP_TO_EDGE=22;
	public static int next=100, texture, framebuffer, program, error, maxTextureSize=4096, activeTexture=GL_TEXTURE0;
	public static final Map<Integer,Integer> boundTextures = new HashMap<>();
	public static final Map<String,Integer> textureParameters = new HashMap<>();
	public static int failAllocations, allocationCalls, viewportWidth, viewportHeight, attribQueries, uniformQueries;
	public static long allocatedBytes, liveTargetBytes, peakTargetBytes;
	public static final Map<Integer,Long> targetBytes = new HashMap<>();
	public static String failShaderContaining;
	public static FloatBuffer attributes;
	public static final Map<Integer,String> sources = new HashMap<>();
	public static final Set<Integer> badShaders = new HashSet<>(), shaders = new HashSet<>(),
		programs = new HashSet<>(), textures = new HashSet<>(), framebuffers = new HashSet<>();
	public static final Map<Integer,List<Integer>> attached = new HashMap<>();
	public static final Map<Integer,Integer> attachments = new HashMap<>();
	public static final Map<String,Integer> locations = new HashMap<>();
	public static final Map<Integer,Integer> ints = new HashMap<>();
	public static int failDrawNumber;
	public static final Map<Integer,float[]> vectors = new HashMap<>(), matrices = new HashMap<>();
	public static final List<Draw> draws = new ArrayList<>();
	public static final class Draw {
		public final int texture, framebuffer, width, height, mode, program;
		public final String fragment;
		public final float[] matrix, size, extent, pixelScale, origin, resolveSpan;
		public final float[][] lcd = new float[5][];
		public final float[] quad = new float[16];
		Draw() {
			program = GLES20.program;
			for (int row=0;row<5;row++) lcd[row] = vectors.get(location(program, row==4 ? "u_lcdBias" : "u_lcdRow"+row));
			List<Integer> shaderIds = attached.get(program);
			fragment = sources.get(shaderIds.get(shaderIds.size()-1));
			matrix = matrices.get(location(program,"matrix"));
			size = vectors.get(location(program,"size"));
			extent = vectors.get(location(program,"extent"));
			resolveSpan = vectors.get(location(program,"resolveSpan"));
			pixelScale = vectors.get(location(program,"displayPixelScale"));
			origin = vectors.get(location(program,"displayPixelOrigin"));
			texture=boundTextures.getOrDefault(GL_TEXTURE0,GLES20.texture); framebuffer=GLES20.framebuffer;
			width=viewportWidth; height=viewportHeight;
			mode=ints.getOrDefault(location(program,"mode"),-1);
			for(int i=0;i<16;i++)quad[i]=attributes.get(i);
		}
	}
	public static void reset() {
		next=100; texture=framebuffer=program=error=failAllocations=allocationCalls=failDrawNumber=0;activeTexture=GL_TEXTURE0;
		attribQueries=uniformQueries=0; allocatedBytes=liveTargetBytes=peakTargetBytes=0;targetBytes.clear();
		vectors.clear(); matrices.clear();
		boundTextures.clear();textureParameters.clear();
		maxTextureSize=4096; failShaderContaining=null;
		sources.clear(); badShaders.clear(); shaders.clear(); programs.clear(); textures.clear();
		framebuffers.clear(); attached.clear(); attachments.clear(); locations.clear(); ints.clear(); draws.clear();
	}
	public static int glCreateShader(int type){int id=next++;shaders.add(id);return id;}
	public static void glShaderSource(int shader,String source){sources.put(shader,source);}
	public static void glCompileShader(int shader){if(failShaderContaining!=null&&sources.get(shader).contains(failShaderContaining))badShaders.add(shader);}
	public static void glGetShaderiv(int shader,int pname,int[] result,int offset){result[offset]=badShaders.contains(shader)?0:1;}
	public static String glGetShaderInfoLog(int shader){return "injected compilation failure";}
	public static void glDeleteShader(int shader){shaders.remove(shader);}
	public static int glCreateProgram(){int id=next++;programs.add(id);attached.put(id,new ArrayList<>());return id;}
	public static void glAttachShader(int p,int shader){attached.get(p).add(shader);}
	public static void glLinkProgram(int p){}
	public static void glGetProgramiv(int p,int pname,int[] result,int offset){result[offset]=1;}
	public static String glGetProgramInfoLog(int p){return "";}
	public static void glDeleteProgram(int p){programs.remove(p);}
	public static void glGetIntegerv(int pname,int[] result,int offset){result[offset]=maxTextureSize;}
	public static void glDisable(int flag){}
	public static void glActiveTexture(int unit){activeTexture=unit;}
	public static void glBindTexture(int target,int id){texture=id;boundTextures.put(activeTexture,id);}
	public static int boundTexture0(){return boundTextures.getOrDefault(GL_TEXTURE0,0);}
	public static int boundTextureActive(){return boundTextures.getOrDefault(activeTexture,0);}
	public static void glTexParameteri(int target,int pname,int value){textureParameters.put(boundTextureActive()+":"+pname,value);}
	public static void glBindFramebuffer(int target,int id){framebuffer=id;}
	public static void glViewport(int x,int y,int width,int height){viewportWidth=width;viewportHeight=height;}
	public static void glDrawArrays(int type,int offset,int count){
		if(framebuffer!=0&&attachments.get(framebuffer)==boundTexture0())throw new AssertionError("Texture feedback loop");
		draws.add(new Draw());
		if(failDrawNumber==draws.size())error=1282;
	}
	public static int glGetError(){int result=error;error=0;return result;}
	public static void glUseProgram(int p){program=p;}
	public static int glGetAttribLocation(int p,String name){attribQueries++;return name.equals("a_position")?0:1;}
	public static int glGetUniformLocation(int p,String name){uniformQueries++;return location(p,name);}
	private static int location(int p,String name){return locations.computeIfAbsent(p+":"+name,k->locations.size()+1);}
	public static void glVertexAttribPointer(int index,int size,int type,boolean normalized,int stride,Buffer buffer){if(index==0)attributes=(FloatBuffer)buffer;}
	public static void glEnableVertexAttribArray(int index){}
	public static void glUniform1i(int location,int value){ints.put(location,value);}
	public static void glUniform2f(int location,float x,float y){vectors.put(location,new float[]{x,y});}
	public static void glUniformMatrix4fv(int location,int count,boolean transpose,float[] value,int offset){matrices.put(location,java.util.Arrays.copyOfRange(value,offset,offset+16));}
	public static void glUniform4fv(int location,int count,float[] value,int offset){vectors.put(location,java.util.Arrays.copyOfRange(value,offset,offset+4));}
	public static void glUniform1f(int location,float value){}
	public static void glGenTextures(int count,int[] result,int offset){result[offset]=next++;textures.add(result[offset]);}
	public static void glTexImage2D(int target,int level,int format,int width,int height,int border,int type,int storage,Buffer pixels){
		allocationCalls++; allocatedBytes+=(long)width*height*4;
		if(pixels==null){long bytes=(long)width*height*4;Long old=targetBytes.put(boundTextureActive(),bytes);liveTargetBytes+=bytes-(old==null?0:old);peakTargetBytes=Math.max(peakTargetBytes,liveTargetBytes);}
		if(width>maxTextureSize||height>maxTextureSize)throw new AssertionError("Texture size exceeded");
		if((long)width*height>8*1024*1024)throw new AssertionError("Pixel budget exceeded");
		if(failAllocations>0){failAllocations--;error=1285;}
	}
	public static void glGenFramebuffers(int count,int[] result,int offset){result[offset]=next++;framebuffers.add(result[offset]);}
	public static void glFramebufferTexture2D(int target,int attachment,int textureTarget,int id,int level){attachments.put(framebuffer,boundTexture0());}
	public static int glCheckFramebufferStatus(int target){return GL_FRAMEBUFFER_COMPLETE;}
	public static void glDeleteFramebuffers(int count,int[] ids,int offset){framebuffers.remove(ids[offset]);attachments.remove(ids[offset]);}
	public static void glDeleteTextures(int count,int[] ids,int offset){textures.remove(ids[offset]);Long bytes=targetBytes.remove(ids[offset]);if(bytes!=null)liveTargetBytes-=bytes;}
}
